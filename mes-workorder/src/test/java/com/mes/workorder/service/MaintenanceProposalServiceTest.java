package com.mes.workorder.service;

import com.mes.common.exception.BizException;
import com.mes.common.mapper.SysAuditLogMapper;
import com.mes.common.security.CurrentUser;
import com.mes.common.security.UserContext;
import com.mes.common.service.AuditService;
import com.mes.workorder.dto.CreateWorkOrderDTO;
import com.mes.workorder.dto.MaintenanceProposalDTO;
import com.mes.workorder.entity.MaintenanceProposal;
import com.mes.workorder.entity.WorkOrder;
import com.mes.workorder.mapper.MaintenanceProposalMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MaintenanceProposalServiceTest {

    private MaintenanceProposalMapper proposalMapper;
    private WorkOrderService workOrderService;
    private MaintenanceProposalService service;

    @BeforeEach
    void setUp() {
        proposalMapper = mock(MaintenanceProposalMapper.class);
        workOrderService = mock(WorkOrderService.class);
        service = new MaintenanceProposalService(proposalMapper, workOrderService,
                new AuditService(mock(SysAuditLogMapper.class)));
        UserContext.set(new CurrentUser(1L, "admin", "ADMIN"));
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void create_setsPendingAndAudit() {
        when(proposalMapper.insert(any(MaintenanceProposal.class))).thenAnswer(invocation -> {
            MaintenanceProposal p = invocation.getArgument(0);
            p.setId(9L);
            return 1;
        });
        MaintenanceProposalDTO dto = new MaintenanceProposalDTO();
        dto.setDeviceCode("DEV-001");
        dto.setTitle("Spindle temperature rising");
        dto.setSeverity("HIGH");

        MaintenanceProposal created = service.create(dto);

        assertNotNull(created.getId());
        assertEquals("PENDING", created.getStatus());
        assertEquals("HIGH", created.getSeverity());
        verify(proposalMapper).insert(any(MaintenanceProposal.class));
    }

    @Test
    void approve_createsMaintenanceWorkOrder() {
        MaintenanceProposal proposal = new MaintenanceProposal();
        proposal.setId(9L);
        proposal.setDeviceCode("DEV-001");
        proposal.setDeviceName("CNC A1");
        proposal.setTitle("Spindle vibration");
        proposal.setSeverity("HIGH");
        proposal.setStatus("PENDING");
        proposal.setDeleted(0);
        when(proposalMapper.selectById(9L)).thenReturn(proposal);
        when(workOrderService.create(any(CreateWorkOrderDTO.class))).thenAnswer(invocation -> {
            WorkOrder wo = new WorkOrder();
            wo.setId(555L);
            wo.setOrderNo("WO-MAINT-555");
            return wo;
        });

        MaintenanceProposal approved = service.approve(9L, "ok");

        assertEquals("APPROVED", approved.getStatus());
        assertEquals(555L, approved.getWorkOrderId());
        assertEquals(1L, approved.getDecidedBy());
        ArgumentCaptor<CreateWorkOrderDTO> captor = ArgumentCaptor.forClass(CreateWorkOrderDTO.class);
        verify(workOrderService).create(captor.capture());
        assertEquals("HIGH", captor.getValue().getPriority());
        assertEquals("DEV-001", captor.getValue().getProductModel());
        assertEquals(1, captor.getValue().getPlanQuantity());
        verify(proposalMapper).updateById(proposal);
    }

    @Test
    void reject_marksRejectedAndCannotProcessTwice() {
        MaintenanceProposal proposal = new MaintenanceProposal();
        proposal.setId(10L);
        proposal.setStatus("PENDING");
        proposal.setDeleted(0);
        when(proposalMapper.selectById(10L)).thenReturn(proposal);

        MaintenanceProposal rejected = service.reject(10L, "duplicate");
        assertEquals("REJECTED", rejected.getStatus());
        assertEquals("duplicate", rejected.getDecisionRemark());

        assertEquals(400, assertThrows(BizException.class, () -> service.reject(10L, "again")).getCode());
    }
}
