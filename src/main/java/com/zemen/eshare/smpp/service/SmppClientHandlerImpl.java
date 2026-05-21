package com.zemen.eshare.smpp.service;

import io.smppgateway.smpp.client.SmppClientHandler.DeliverSmResult;
import io.smppgateway.smpp.client.SmppClientHandler;
import io.smppgateway.smpp.client.SmppClientSession;
import io.smppgateway.smpp.pdu.DeliverSm;
import com.zemen.eshare.smpp.entity.SmsMessage;
import com.zemen.eshare.smpp.repository.SmsMessageRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
@Slf4j
public class SmppClientHandlerImpl implements SmppClientHandler {

    private final SmsMessageRepository messageRepository;
    private final SseService sseService;
    private final SmppGatewayService gatewayService;

    // Use @Lazy on SmppGatewayService to avoid circular dependency
    public SmppClientHandlerImpl(SmsMessageRepository messageRepository,
                                 SseService sseService,
                                 @Lazy SmppGatewayService gatewayService) {
        this.messageRepository = messageRepository;
        this.sseService = sseService;
        this.gatewayService = gatewayService;
    }

    @Override
    public DeliverSmResult handleDeliverSm(SmppClientSession session, DeliverSm pdu) {
        try {
            if (pdu.esmClass().isDeliveryReceipt()) {
                String targetMessageId = extractMessageId(pdu);
                String rawDlrText = extractRawText(pdu);
                String dlrStatus = extractDlrStatus(pdu);
                
                sseService.log("DLR received. Target message ID: " + targetMessageId + " | Content: " + rawDlrText);
                
                if (targetMessageId != null) {
                    // SMPP specs allow Hex or Dec message IDs in DLRs. Let's try direct lookup,
                    // and if not found, let's try hex-to-dec or dec-to-hex lookup to be robust.
                    Optional<SmsMessage> optionalMessage = messageRepository.findByMessageId(targetMessageId);
                    
                    if (optionalMessage.isEmpty()) {
                        // Fallback hex/dec parsing
                        optionalMessage = tryAlternativeFormatLookup(targetMessageId);
                    }
                    
                    if (optionalMessage.isPresent()) {
                        SmsMessage message = optionalMessage.get();
                        message.setStatus(dlrStatus);
                        message.setUpdatedAt(LocalDateTime.now());
                        messageRepository.save(message);
                        
                        sseService.log("Updated SMS record ID " + message.getId() + " status to " + dlrStatus);
                        sseService.broadcast("message", message);
                        broadcastMetrics();
                    } else {
                        log.warn("DLR target message ID '{}' was not found in our database.", targetMessageId);
                        sseService.log("Warning: DLR for Message ID '" + targetMessageId + "' could not be matched to any sent message.");
                    }
                }
            } else {
                // Regular MO Message (Mobile Originated)
                String sourceAddress = pdu.sourceAddress().address();
                String destAddress = pdu.destAddress().address();
                
                // Decode message content
                String messageContent;
                if (pdu.shortMessage() != null) {
                    messageContent = new String(pdu.shortMessage(), StandardCharsets.UTF_8);
                } else {
                    messageContent = "";
                }
                
                sseService.log("MO message received from " + sourceAddress + " -> " + destAddress + " | Text: " + messageContent);
                
                SmsMessage moMessage = SmsMessage.builder()
                        .source(sourceAddress)
                        .destination(destAddress)
                        .text(messageContent)
                        .status("DELIVERED") // MO is already delivered when received
                        .direction("INBOUND")
                        .createdAt(LocalDateTime.now())
                        .updatedAt(LocalDateTime.now())
                        .build();
                
                messageRepository.save(moMessage);
                sseService.broadcast("message", moMessage);
                broadcastMetrics();
            }
        } catch (Exception e) {
            log.error("Error handling DELIVER_SM PDU", e);
            sseService.log("Error processing incoming PDU: " + e.getMessage());
        }
        return DeliverSmResult.success();
    }

    @Override
    public void sessionBound(SmppClientSession s) {
        log.info("SMPP Session bound successfully: {}", s);
        sseService.log("SMPP Session Bound successfully.");
        gatewayService.updateConnectionState(true);
    }

    @Override
    public void sessionUnbound(SmppClientSession s) {
        log.info("SMPP Session unbound: {}", s);
        sseService.log("SMPP Session Unbound.");
        gatewayService.updateConnectionState(false);
    }

    // Helper to extract message ID from DLR body
    private String extractMessageId(DeliverSm pdu) {
        if (pdu.shortMessage() == null) return null;
        String text = extractRawText(pdu);
        
        // Standard DLR receipt text formats contain "id:xxxxxxxx"
        Pattern pattern = Pattern.compile("(?i)\\bid:([a-zA-Z0-9_-]+)");
        Matcher matcher = pattern.matcher(text);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return null;
    }

    // Helper to extract status from DLR body
    private String extractDlrStatus(DeliverSm pdu) {
        if (pdu.shortMessage() == null) return "DELIVERED";
        String text = extractRawText(pdu);
        
        Pattern pattern = Pattern.compile("(?i)\\bstat:([A-Z0-9]+)");
        Matcher matcher = pattern.matcher(text);
        if (matcher.find()) {
            String stat = matcher.group(1).toUpperCase();
            switch (stat) {
                case "DELIVRD":
                    return "DELIVERED";
                case "EXPIRED":
                case "DELETED":
                case "UNDELIV":
                case "REJECTD":
                    return "FAILED";
                case "ACCEPTD":
                case "UNKNOWN":
                    return "SENT";
                default:
                    return "DELIVERED";
            }
        }
        return "DELIVERED";
    }

    private String extractRawText(DeliverSm pdu) {
        if (pdu.shortMessage() == null) return "";
        return new String(pdu.shortMessage(), StandardCharsets.US_ASCII).trim();
    }

    private Optional<SmsMessage> tryAlternativeFormatLookup(String rawId) {
        // Try interpreting as decimal if hex, or hex if decimal
        try {
            // Hex to Dec
            long decimalValue = Long.parseLong(rawId, 16);
            Optional<SmsMessage> msg = messageRepository.findByMessageId(String.valueOf(decimalValue));
            if (msg.isPresent()) return msg;
        } catch (NumberFormatException ignored) {}

        try {
            // Dec to Hex
            long decValue = Long.parseLong(rawId);
            String hexValue = Long.toHexString(decValue).toUpperCase();
            Optional<SmsMessage> msg = messageRepository.findByMessageId(hexValue);
            if (msg.isPresent()) return msg;
            
            // Hex with leading zeros or lowercase
            msg = messageRepository.findByMessageId(hexValue.toLowerCase());
            if (msg.isPresent()) return msg;
        } catch (NumberFormatException ignored) {}

        return Optional.empty();
    }

    private void broadcastMetrics() {
        try {
            long totalSent = messageRepository.countByDirection("OUTBOUND");
            long totalDelivered = messageRepository.countByStatus("DELIVERED");
            long totalFailed = messageRepository.countByStatus("FAILED");
            long totalInbound = messageRepository.countByDirection("INBOUND");
            
            String metricsJson = String.format(
                "{\"totalSent\":%d,\"totalDelivered\":%d,\"totalFailed\":%d,\"totalInbound\":%d}",
                totalSent, totalDelivered, totalFailed, totalInbound
            );
            sseService.broadcast("metrics", metricsJson);
        } catch (Exception e) {
            log.error("Failed to broadcast metrics", e);
        }
    }
}
