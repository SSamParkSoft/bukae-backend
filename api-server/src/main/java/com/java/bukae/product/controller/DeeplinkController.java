package com.java.bukae.product.controller;

import com.java.bukae.product.controller.docs.DeeplinkControllerDocs;
import com.java.bukae.product.dto.DeeplinkDto;
import com.java.bukae.product.service.DeeplinkService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Slf4j
@RestController
@RequestMapping("/api/v1/product")
@RequiredArgsConstructor
public class DeeplinkController implements DeeplinkControllerDocs {

    private final DeeplinkService deeplinkService;

    @Override
    @PostMapping("/deeplink")
    public ResponseEntity<List<DeeplinkDto.Response>> generateDeeplink(
            @RequestBody @Valid DeeplinkDto.Request request) {
        List<DeeplinkDto.Response> responses = deeplinkService.generateDeeplinks(request);
        return ResponseEntity.ok(responses);
    }
}
