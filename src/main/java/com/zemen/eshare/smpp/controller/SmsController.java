package com.zemen.eshare.smpp.controller;

import com.zemen.eshare.smpp.config.SmppProperties;
import com.zemen.eshare.smpp.entity.SmsMessage;
import com.zemen.eshare.smpp.repository.SmsMessageRepository;
import com.zemen.eshare.smpp.service.SmppGatewayService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
@CrossOrigin(origins = "*")
public class SmsController {

    private final SmppGatewayService gatewayService;
    private final SmsMessageRepository messageRepository;
    private final SmppProperties properties;

    public SmsController(SmppGatewayService gatewayService,
                         SmsMessageRepository messageRepository,
                         SmppProperties properties) {
        this.gatewayService = gatewayService;
        this.messageRepository = messageRepository;
        this.properties = properties;
    }

    @PostMapping("/sms/send")
    public ResponseEntity<SmsMessage> sendSms(@Valid @RequestBody SmsSendRequest request) {
        SmsMessage smsMessage;
        if (request.getSource() != null || request.getSourceTon() != null || request.getSourceNpi() != null) {
            byte ton = request.getSourceTon() != null ? request.getSourceTon() : properties.getSourceTon();
            byte npi = request.getSourceNpi() != null ? request.getSourceNpi() : properties.getSourceNpi();
            String source = request.getSource() != null ? request.getSource() : properties.getSourceAddress();
            smsMessage = gatewayService.sendSms(source, request.getDestination(), request.getText(), ton, npi);
        } else {
            smsMessage = gatewayService.sendSms(request.getDestination(), request.getText());
        }
        return ResponseEntity.ok(smsMessage);
    }

    @GetMapping("/sms/logs")
    public ResponseEntity<List<SmsMessage>> getLogs() {
        return ResponseEntity.ok(messageRepository.findTop100ByOrderByCreatedAtDesc());
    }

    @GetMapping("/smpp/status")
    public ResponseEntity<Map<String, Object>> getSmppStatus() {
        Map<String, Object> statusMap = new HashMap<>();
        statusMap.put("status", gatewayService.getConnectionStatus());
        statusMap.put("host", properties.getHost());
        statusMap.put("port", properties.getPort());
        statusMap.put("systemId", properties.getSystemId());
        statusMap.put("bindType", properties.getBindType());
        statusMap.put("windowSize", properties.getWindowSize());
        statusMap.put("sourceAddress", properties.getSourceAddress());
        statusMap.put("sourceTon", properties.getSourceTon());
        statusMap.put("sourceNpi", properties.getSourceNpi());
        return ResponseEntity.ok(statusMap);
    }

    @PostMapping("/smpp/connect")
    public ResponseEntity<Map<String, String>> connect() {
        gatewayService.connect();
        Map<String, String> response = new HashMap<>();
        response.put("message", "Connect command dispatched");
        response.put("status", gatewayService.getConnectionStatus());
        return ResponseEntity.ok(response);
    }

    @PostMapping("/smpp/disconnect")
    public ResponseEntity<Map<String, String>> disconnect() {
        gatewayService.disconnect();
        Map<String, String> response = new HashMap<>();
        response.put("message", "Disconnect command dispatched");
        response.put("status", gatewayService.getConnectionStatus());
        return ResponseEntity.ok(response);
    }

    @GetMapping("/sms/metrics")
    public ResponseEntity<Map<String, Long>> getMetrics() {
        Map<String, Long> metrics = new HashMap<>();
        metrics.put("totalSent", messageRepository.countByDirection("OUTBOUND"));
        metrics.put("totalDelivered", messageRepository.countByStatus("DELIVERED"));
        metrics.put("totalFailed", messageRepository.countByStatus("FAILED"));
        metrics.put("totalInbound", messageRepository.countByDirection("INBOUND"));
        return ResponseEntity.ok(metrics);
    }

    @Data
    public static class SmsSendRequest {
        @NotBlank(message = "Destination cannot be blank")
        private String destination;

        @NotBlank(message = "Message text cannot be blank")
        private String text;

        private String source;
        private Byte sourceTon;
        private Byte sourceNpi;
    }
}
