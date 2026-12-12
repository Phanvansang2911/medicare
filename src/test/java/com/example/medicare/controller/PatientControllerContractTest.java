package com.example.medicare.controller;

import com.example.medicare.dto.PatientUpdateRequest;
import jakarta.validation.Valid;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;

import static org.junit.jupiter.api.Assertions.*;

class PatientControllerContractTest {
    @Test
    void controllerIsRestrictedToPatientRole() {
        PreAuthorize security = PatientController.class.getAnnotation(PreAuthorize.class);
        assertNotNull(security);
        assertEquals("hasRole('PATIENT')", security.value());
    }

    @Test
    void putMeEndpointRequiresValidRequestBody() throws Exception {
        RequestMapping base = PatientController.class.getAnnotation(RequestMapping.class);
        assertArrayEquals(new String[]{"/api/patients"}, base.value());
        Method method = PatientController.class.getMethod("updateMe", PatientUpdateRequest.class);
        assertArrayEquals(new String[]{"/me"}, method.getAnnotation(PutMapping.class).value());
        Parameter parameter = method.getParameters()[0];
        assertNotNull(parameter.getAnnotation(Valid.class));
        assertNotNull(parameter.getAnnotation(RequestBody.class));
    }
}