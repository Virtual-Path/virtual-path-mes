package com.mes.auth.service;

import com.mes.auth.dto.WebhookSubscriptionDTO;
import com.mes.auth.dto.WebhookSubscriptionVO;
import com.mes.common.entity.SysAuditLog;
import com.mes.common.entity.SysWebhookSubscription;
import com.mes.common.exception.BizException;
import com.mes.common.mapper.SysAuditLogMapper;
import com.mes.common.mapper.SysWebhookSubscriptionMapper;
import com.mes.common.security.CurrentUser;
import com.mes.common.security.UserContext;
import com.mes.common.service.AuditService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WebhookSubscriptionServiceTest {

    private SysWebhookSubscriptionMapper mapper;
    private WebhookSubscriptionService service;

    @BeforeEach
    void setUp() {
        mapper = mock(SysWebhookSubscriptionMapper.class);
        service = new WebhookSubscriptionService(mapper,
                new AuditService(mock(SysAuditLogMapper.class)));
        UserContext.set(new CurrentUser(1L, "admin", "ADMIN"));
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void create_generatesSecretAndValidatesEventTypes() {
        when(mapper.insert(any(SysWebhookSubscription.class))).thenAnswer(invocation -> {
            SysWebhookSubscription saved = invocation.getArgument(0);
            saved.setId(5L);
            return 1;
        });
        WebhookSubscriptionDTO dto = new WebhookSubscriptionDTO();
        dto.setName(" ERP Hook ");
        dto.setUrl("https://example.test/mes/webhook");
        dto.setEventTypes(List.of("workorder.created", "workorder.created", "workorder.completed"));
        dto.setActive(true);

        WebhookSubscriptionVO created = service.create(dto);

        assertNotNull(created.getSecret());
        assertTrue(created.getSecret().startsWith("whsec_"));
        assertEquals(List.of("workorder.created", "workorder.completed"), created.getEventTypes());
        assertEquals("ERP Hook", created.getName());
        ArgumentCaptor<SysWebhookSubscription> captor = ArgumentCaptor.forClass(SysWebhookSubscription.class);
        verify(mapper).insert(captor.capture());
        assertEquals("workorder.created,workorder.completed", captor.getValue().getEventTypes());
        assertEquals(created.getSecret(), captor.getValue().getSecret());
    }

    @Test
    void create_rejectsInvalidUrlAndEventType() {
        WebhookSubscriptionDTO badUrl = new WebhookSubscriptionDTO();
        badUrl.setName("hook");
        badUrl.setUrl("ftp://example.test/hook");
        assertEquals(400, assertThrows(BizException.class, () -> service.create(badUrl)).getCode());

        WebhookSubscriptionDTO badEvent = new WebhookSubscriptionDTO();
        badEvent.setName("hook");
        badEvent.setUrl("https://example.test/hook");
        badEvent.setEventTypes(List.of("BAD EVENT"));
        assertEquals(400, assertThrows(BizException.class, () -> service.create(badEvent)).getCode());
    }

    @Test
    void list_hidesSecretAndEncryptsNothingInVo() {
        SysWebhookSubscription sub = new SysWebhookSubscription();
        sub.setId(5L);
        sub.setName("ERP");
        sub.setUrl("https://example.test/hook");
        sub.setEventTypes("*");
        sub.setSecret("whsec_internal_secret");
        sub.setActive(1);
        sub.setDeleted(0);
        when(mapper.selectList(any())).thenReturn(List.of(sub));

        List<WebhookSubscriptionVO> list = service.list();

        assertEquals(1, list.size());
        assertEquals(null, list.get(0).getSecret());
        assertTrue(list.get(0).isSecretConfigured());
        assertEquals(List.of("*"), list.get(0).getEventTypes());
    }

    @Test
    void rotateSecret_returnsNewSecretOnce() {
        SysWebhookSubscription sub = new SysWebhookSubscription();
        sub.setId(5L);
        sub.setName("ERP");
        sub.setEventTypes("*");
        sub.setSecret("old-secret-1234567890");
        sub.setDeleted(0);
        when(mapper.selectById(5L)).thenReturn(sub);

        WebhookSubscriptionVO rotated = service.rotateSecret(5L);

        assertNotNull(rotated.getSecret());
        assertTrue(rotated.getSecret().startsWith("whsec_"));
        verify(mapper).updateById(sub);
    }
}
