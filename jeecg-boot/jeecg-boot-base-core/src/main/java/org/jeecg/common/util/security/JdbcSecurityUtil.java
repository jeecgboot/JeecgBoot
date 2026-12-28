package org.jeecg.common.util.security;

import org.jeecg.common.exception.JeecgBootException;
import org.jeecg.common.util.oConvertUtils;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * JDBC连接安全校验工具类
 *
 * 修复说明:
 *   原实现仅检查 URL 中 '?' 之后的参数，且黑名单仅包含 5 个 PostgreSQL 参数。
 *   存在以下安全隐患：
 *     1. MySQL 危险参数 (allowLoadLocalInfile, autoDeserialize 等) 未覆盖
 *     2. H2 使用 ';' 分隔参数，完全绕过 '?' 检查
 *     3. MySQL multi-host 语法 '(host,param=val)' 和 address-block 语法不使用 '?'
 *
 *   修复方案: 对 URL 全文做 toLowerCase() + contains() 匹配，
 *   覆盖所有参数分隔符格式 (?, ;, (), address=)，并扩展黑名单覆盖全部主流驱动。
 *
 * 【issues/9947】二次加固:
 *   1. Connector/J 等驱动在解析 URL 时会先对参数名做一次 URL 解码，
 *      原实现只匹配原始字符串，'%61llowLoadLocalInfile=true' 可以绕过检查。
 *      现对【原文】和【URL 解码一次后的文本】分别匹配（同时去掉空白字符，防止 "INIT = ..." 一类空格绕过）。
 *   2. 补齐 MySQL 可通过 URL 指定实现类的参数（propertiesTransform 等），这些参数会被驱动加载实例化。
 *   3. 同步把 MySQL 驱动升级到 8.0.33+（com.mysql:mysql-connector-j），修复 propertiesTransform 驱动侧问题。
 *
 * @Author taoYan
 * @Date 2022/8/10 18:15
 */
public class JdbcSecurityUtil {

    /**
     * 全驱动危险参数黑名单 (全小写，用于 contains 匹配)
     *
     * 使用 URL 全文 contains 匹配策略，覆盖所有参数分隔符:
     *   - 标准格式: ?key=value&key=value
     *   - H2 格式:  ;KEY=value
     *   - MySQL multi-host: (host,key=value)
     *   - MySQL address-block: address=(key=value)
     */
    private static final String[] UNSAFE_PARAMS = {
            // === MySQL / MariaDB ===
            // 文件读取相关
            "allowloadlocalinfile",       // LOAD DATA LOCAL INFILE
            "allowurlinlocalinfile",      // 通过 URL 读取远程文件
            "allowloadlocalinfileinpath", // 指定路径文件读取
            // 反序列化相关
            "autodeserialize",            // 启用反序列化
            "queryinterceptors",          // 查询拦截器 (反序列化触发点)
            "statementinterceptors",      // 语句拦截器 (反序列化触发点)
            "detectcustomcollations",     // 自定义排序规则检测 (反序列化触发点)
            // 配合攻击
            "maxallowedpacket",           // 突破数据包大小限制
            // 可通过 URL 指定实现类、由驱动加载并实例化的参数（任意类实例化，存在 RCE 风险）
            "propertiestransform",            // ConnectionPropertiesTransform 实现类（CVE-2023-21971，#9947）
            "exceptioninterceptors",          // 异常拦截器类
            "connectionlifecycleinterceptors",// 连接生命周期拦截器类
            "authenticationplugins",          // 认证插件类
            "defaultauthenticationplugin",    // 默认认证插件类
            "authenticationfidocallbackhandler", // FIDO 回调类（8.0.33+）
            "profilereventhandler",           // 性能分析事件处理器类
            "clientinfoprovider",             // 客户端信息提供者类
            "loadbalanceexceptionchecker",    // 负载均衡异常判断类
            "loadbalancesqlstatefailover",    // 负载均衡故障转移类
            "loadbalancesqlexceptionsubclassfailover", // 负载均衡故障转移类
            "ha_loadbalancestrategy",         // 负载均衡策略类
            "serverconfigcachefactory",       // 服务端配置缓存工厂类
            "parseinfocachefactory",          // 解析信息缓存工厂类（8.0.27）
            "queryinfocachefactory",          // 查询信息缓存工厂类（8.0.33+）
            "logger=",                        // 自定义日志实现类

            // === PostgreSQL ===
            // https://github.com/pgjdbc/pgjdbc/security/advisories/GHSA-v7wg-cpwc-24m4
            "socketfactory",              // 任意类实例化 RCE
            "socketfactoryarg",           // socketFactory 构造参数
            "sslfactory",                 // SSL 工厂类加载
            "sslhostnameverifier",        // SSL 主机名验证器类加载
            "sslpasswordcallback",        // SSL 密码回调类加载
            "authenticationpluginclassname", // 认证插件类加载
            "jaasapplicationname",        // JAAS 认证攻击
            // 【安全 GHSA-jq87-2rf2-wvm3】pgjdbc 日志参数会初始化 FileHandler 向指定路径写文件（连接失败也写），需拦截
            "loggerlevel",                // 日志级别（触发 FileHandler 初始化）
            "loggerfile",                 // 日志文件路径（任意文件写入）

            // === H2 ===
            "init=",                      // 连接初始化 SQL (带 '=' 防止匹配到正常单词 'init')
            "runscript",                  // 远程/本地 SQL 脚本加载
            "trace_level_system_out",     // 系统信息泄露

            // === Apache Calcite ===
            "jdbc:calcite:",              // Calcite 连接协议：可经 model=inline 的 functions 注册任意类 UDF 实现 RCE
    };

    /**
     * 危险 JDBC 驱动黑名单（小写比较）。仅拦截已知可被用于任意代码执行的驱动，
     * 其余驱动（含各类国产/大数据数据库自定义驱动）一律放行，避免误伤正常业务。
     */
    private static final String[] FORBIDDEN_DRIVERS = {
            // Apache Calcite：可经 model=inline 的 functions 注册任意类为 UDF 实现 RCE
            "org.apache.calcite.jdbc.driver",
            "org.apache.calcite.jdbc.calcitedriver",
    };

    /**
     * 校验 JDBC URL 是否包含危险参数
     *
     * @param jdbcUrl JDBC 连接地址
     * @throws JeecgBootException 包含危险参数时抛出
     */
    public static void validate(String jdbcUrl) {
        if (oConvertUtils.isEmpty(jdbcUrl)) {
            return;
        }

        // 去掉空白字符后再匹配，避免通过参数名两侧加空格（如 "INIT = ..."）绕过
        String compactUrl = jdbcUrl.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
        // 驱动解析参数名时会做一次 URL 解码（UTF-8，'+' 视为空格），校验必须基于驱动实际看到的文本
        String compactDecodedUrl = decodePercentOnce(jdbcUrl).replaceAll("\\s+", "").toLowerCase(Locale.ROOT);

        for (String unsafeParam : UNSAFE_PARAMS) {
            if (compactUrl.contains(unsafeParam) || compactDecodedUrl.contains(unsafeParam)) {
                throw new JeecgBootException("连接地址有安全风险，包含不安全参数【" + unsafeParam + "】");
            }
        }
    }

    /**
     * 做一次容错的 URL 解码（UTF-8，规则同 {@link java.net.URLDecoder}：'+' 视为空格）。
     * 只解码一次，与 Connector/J 解析参数名的行为一致；不合法的百分号转义保持原样，不抛出异常。
     */
    private static String decodePercentOnce(String value) {
        int length = value.length();
        StringBuilder out = new StringBuilder(length);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int i = 0;
        while (i < length) {
            char c = value.charAt(i);
            if (c == '+') {
                out.append(' ');
                i++;
            } else if (c == '%') {
                int j = i;
                while (j + 2 < length && value.charAt(j) == '%') {
                    int high = Character.digit(value.charAt(j + 1), 16);
                    int low = Character.digit(value.charAt(j + 2), 16);
                    if (high < 0 || low < 0) {
                        break;
                    }
                    bytes.write((high << 4) | low);
                    j += 3;
                }
                if (j > i) {
                    // 连续的 %XX 字节一起按 UTF-8 解码，避免多字节字符被拆开
                    out.append(bytes.toString(StandardCharsets.UTF_8));
                    bytes.reset();
                    i = j;
                } else {
                    out.append(c);
                    i++;
                }
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    /**
     * 校验驱动类名是否为已知危险驱动（黑名单）。
     * 驱动为空时放行（由 DriverManager 按 URL 自动识别，URL 已由 {@link #validate(String)} 拦掉危险协议）；
     * 命中黑名单（如 Calcite）时抛出异常。
     *
     * @param driverClassName JDBC 驱动类名
     * @throws JeecgBootException 命中危险驱动黑名单时抛出
     */
    public static void validateDriver(String driverClassName) {
        if (oConvertUtils.isEmpty(driverClassName)) {
            return;
        }
        String lower = driverClassName.trim().toLowerCase(Locale.ROOT);
        for (String forbidden : FORBIDDEN_DRIVERS) {
            if (forbidden.equals(lower)) {
                throw new JeecgBootException("不支持的数据库驱动【" + driverClassName + "】，存在安全风险，已拒绝");
            }
        }
    }
}
