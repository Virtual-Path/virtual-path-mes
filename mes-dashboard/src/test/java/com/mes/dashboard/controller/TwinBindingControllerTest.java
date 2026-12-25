package com.mes.dashboard.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mes.common.exception.BizException;
import com.mes.common.exception.GlobalExceptionHandler;
import com.mes.dashboard.dto.TwinBindingTestRequest;
import com.mes.dashboard.dto.TwinBindingTestResponse;
import com.mes.dashboard.dto.TwinPointBindingDTO;
import com.mes.dashboard.dto.TwinPointBindingVO;
import com.mes.dashboard.service.TwinPointBindingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class TwinBindingControllerTest {

    @Mock
    private TwinPointBindingService bindingService;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new TwinBindingController(bindingService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private TwinPointBindingVO sampleVo() {
        TwinPointBindingVO vo = new TwinPointBindingVO();
        vo.setId("12");
        vo.setDeviceId("DEV-001");
        vo.setPointKey("holding:40001");
        vo.setModelInstanceId("st_20");
        vo.setProperty("state");
        vo.setValueType("enum");
        vo.setMapping(new LinkedHashMap<>(Map.of("enumMap", Map.of("0", "IDLE", "1", "RUNNING"))));
        vo.setEnabled(true);
        vo.setRemark("main gate");
        return vo;
    }

    @Test
    void listReturnsBindingsAndPassesOptionalFilters() throws Exception {
        when(bindingService.list("DEV-001", "st_20")).thenReturn(List.of(sampleVo()));

        mockMvc.perform(get("/dashboard/twin/bindings")
                        .param("deviceId", "DEV-001")
                        .param("modelInstanceId", "st_20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data[0].id").value("12"))
                .andExpect(jsonPath("$.data[0].deviceId").value("DEV-001"))
                .andExpect(jsonPath("$.data[0].pointKey").value("holding:40001"))
                .andExpect(jsonPath("$.data[0].modelInstanceId").value("st_20"))
                .andExpect(jsonPath("$.data[0].property").value("state"))
                .andExpect(jsonPath("$.data[0].valueType").value("enum"))
                .andExpect(jsonPath("$.data[0].mapping.enumMap['1']").value("RUNNING"))
                .andExpect(jsonPath("$.data[0].enabled").value(true))
                .andExpect(jsonPath("$.data[0].remark").value("main gate"));

        verify(bindingService).list("DEV-001", "st_20");
    }

    @Test
    void listWithoutFiltersPassesNulls() throws Exception {
        when(bindingService.list(isNull(), isNull())).thenReturn(List.of());

        mockMvc.perform(get("/dashboard/twin/bindings"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data").isEmpty());

        verify(bindingService).list(null, null);
    }

    @Test
    void createBindsJsonBodyIncludingNestedMapping() throws Exception {
        when(bindingService.create(any(TwinPointBindingDTO.class))).thenReturn(sampleVo());
        String body = objectMapper.writeValueAsString(Map.of(
                "deviceId", "DEV-001",
                "pointKey", "holding:40001",
                "modelInstanceId", "st_20",
                "property", "state",
                "valueType", "enum",
                "mapping", Map.of("enumMap", Map.of("0", "IDLE", "1", "RUNNING")),
                "enabled", true,
                "remark", "main gate"));

        mockMvc.perform(post("/dashboard/twin/bindings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value("12"))
                .andExpect(jsonPath("$.data.mapping.enumMap['0']").value("IDLE"));

        ArgumentCaptor<TwinPointBindingDTO> captor = ArgumentCaptor.forClass(TwinPointBindingDTO.class);
        verify(bindingService).create(captor.capture());
        TwinPointBindingDTO dto = captor.getValue();
        assertEquals("DEV-001", dto.getDeviceId());
        assertEquals("holding:40001", dto.getPointKey());
        assertEquals("st_20", dto.getModelInstanceId());
        assertEquals("state", dto.getProperty());
        assertEquals("enum", dto.getValueType());
        assertEquals(Boolean.TRUE, dto.getEnabled());
        assertEquals("main gate", dto.getRemark());
        Object enumMap = ((Map<?, ?>) dto.getMapping()).get("enumMap");
        assertTrue(enumMap instanceof Map<?, ?>);
        assertEquals("RUNNING", ((Map<?, ?>) enumMap).get("1"));
    }

    @Test
    void updateAndDeletePassPathId() throws Exception {
        when(bindingService.update(eq(12L), any(TwinPointBindingDTO.class))).thenReturn(sampleVo());

        mockMvc.perform(put("/dashboard/twin/bindings/12")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"deviceId\":\"DEV-001\",\"pointKey\":\"holding:40001\",\"modelInstanceId\":\"st_20\",\"property\":\"state\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value("12"));

        mockMvc.perform(delete("/dashboard/twin/bindings/12"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        verify(bindingService).update(eq(12L), any(TwinPointBindingDTO.class));
        verify(bindingService).delete(12L);
    }

    @Test
    void testEndpointReturnsMappedValue() throws Exception {
        when(bindingService.test(any(TwinBindingTestRequest.class)))
                .thenReturn(new TwinBindingTestResponse(150, 10.0, "number", 7L));
        String body = objectMapper.writeValueAsString(Map.of(
                "id", 7,
                "rawValue", 150,
                "valueType", "number",
                "mapping", Map.of("scale", 0.1, "max", 10)));

        mockMvc.perform(post("/dashboard/twin/bindings/test")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.rawValue").value(150))
                .andExpect(jsonPath("$.data.value").value(10.0))
                .andExpect(jsonPath("$.data.valueType").value("number"))
                .andExpect(jsonPath("$.data.bindingId").value(7));

        ArgumentCaptor<TwinBindingTestRequest> captor = ArgumentCaptor.forClass(TwinBindingTestRequest.class);
        verify(bindingService).test(captor.capture());
        assertEquals(7L, captor.getValue().getId());
        assertEquals(150, captor.getValue().getRawValue());
    }

    @Test
    void businessErrorsBecomeHttpErrorsWithResultEnvelope() throws Exception {
        when(bindingService.create(any(TwinPointBindingDTO.class)))
                .thenThrow(new BizException(400, "设备 ID 不能为空"));

        mockMvc.perform(post("/dashboard/twin/bindings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pointKey\":\"mqtt:speed\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("设备 ID 不能为空"));

        org.mockito.Mockito.doThrow(new BizException(404, "点位绑定不存在")).when(bindingService).delete(99L);
        mockMvc.perform(delete("/dashboard/twin/bindings/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404))
                .andExpect(jsonPath("$.message").value("点位绑定不存在"));

        mockMvc.perform(post("/dashboard/twin/bindings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
        verify(bindingService, never()).delete(1L);
    }
}
