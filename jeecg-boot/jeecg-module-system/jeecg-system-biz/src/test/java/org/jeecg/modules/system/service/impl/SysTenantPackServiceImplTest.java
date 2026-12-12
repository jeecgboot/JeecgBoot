package org.jeecg.modules.system.service.impl;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.jeecg.common.exception.JeecgBootBizTipException;
import org.jeecg.modules.system.entity.SysPackPermission;
import org.jeecg.modules.system.entity.SysTenantPack;
import org.jeecg.modules.system.mapper.SysPackPermissionMapper;
import org.jeecg.modules.system.mapper.SysTenantPackMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SysTenantPackServiceImplTest {

    @Mock
    private SysTenantPackMapper packs;
    @Mock
    private SysPackPermissionMapper permissions;
    @InjectMocks
    private SysTenantPackServiceImpl service;

    @Test
    void grantingMenusKeepsDefaultPackAndUpdatesItsCopies() {
        SysTenantPack template = new SysTenantPack().setId("template").setPackType("default").setPackCode("default1234");
        SysTenantPack copy = new SysTenantPack().setId("copy").setPackType("custom").setPackCode("default1234");
        when(packs.selectById("template")).thenReturn(template);
        when(packs.selectList(any())).thenReturn(List.of(copy));

        service.editPackPermission(new SysTenantPack().setId("template").setPermissionIds("menu"));

        verify(packs, never()).updateById(any(SysTenantPack.class));
        verify(permissions).insert(argThat((SysPackPermission p) -> "template".equals(p.getPackId()) && "menu".equals(p.getPermissionId())));
        verify(permissions).insert(argThat((SysPackPermission p) -> "copy".equals(p.getPackId()) && "menu".equals(p.getPermissionId())));
    }

    @Test
    void clearingCustomPackMenusLeavesPackDetailsAlone() {
        when(packs.selectById("custom")).thenReturn(new SysTenantPack().setId("custom").setPackType("custom"));

        service.editPackPermission(new SysTenantPack().setId("custom").setPermissionIds(""));

        verify(permissions).delete(any(Wrapper.class));
        verify(packs, never()).updateById(any(SysTenantPack.class));
        verify(packs, never()).selectList(any());
    }

    @Test
    void missingPackFailsBeforeWritingMenus() {
        SysTenantPack request = new SysTenantPack().setId("missing").setPermissionIds("menu");

        assertThrows(JeecgBootBizTipException.class, () -> service.editPackPermission(request));
        verifyNoInteractions(permissions);
    }

    @Test
    void editingPackDetailsStillUpdatesThePack() {
        SysTenantPack edit = new SysTenantPack().setId("custom").setPackType("custom").setPackName("renamed").setPermissionIds("menu");

        service.editPackPermission(edit);

        verify(packs).updateById(edit);
    }
}
