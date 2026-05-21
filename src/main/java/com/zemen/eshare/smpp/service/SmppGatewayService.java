package com.zemen.eshare.smpp.service;

import io.smppgateway.smpp.charset.SmppCharset;
import io.smppgateway.smpp.client.SmppClient;
import io.smppgateway.smpp.client.SmppClientSession;
import io.smppgateway.smpp.pdu.SubmitSm;
import io.smppgateway.smpp.pdu.SubmitSmResp;
import io.smppgateway.smpp.types.Address;
import io.smppgateway.smpp.types.DataCoding;
import io.smppgateway.smpp.types.RegisteredDelivery;
import io.smppgateway.smpp.types.SmppBindType;
import com.zemen.eshare.smpp.config.SmppProperties;
import com.zemen.eshare.smpp.entity.SmsMessage;
import com.zemen.eshare.smpp.repository.SmsMessageRepository;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

@Service
@Slf4j
public class SmppGatewayService {

    private final SmppProperties properties;
    private final SmppClientHandlerImpl handler;
    private final SmsMessageRepository messageRepository;
    private final SseService sseService;

    private SmppClient smppClient;
    private final AtomicReference<SmppClientSession> sessionRef = new AtomicReference<>();
    
    @Getter
    private String connectionStatus = "DISCONNECTED"; // DISCONNECTED, CONNECTING, CONNECTED
    
    private final AtomicBoolean desiredStateConnected = new AtomicBoolean(true);
    private int reconnectAttempts = 0;

    public SmppGatewayService(SmppProperties properties,
                               SmppClientHandlerImpl handler,
                               SmsMessageRepository messageRepository,
                               SseService sseService) {
        this.properties = properties;
        this.handler = handler;
        this.messageRepository = messageRepository;
        this.sseService = sseService;
    }

    @PostConstruct
    public void init() {
        sseService.log("Initializing SMPP Gateway Service...");
        setupSmppClient();
        if (desiredStateConnected.get()) {
            triggerConnectAsync();
        }
    }

    private void setupSmppClient() {
        try {
            SmppBindType bindType = SmppBindType.valueOf(properties.getBindType().toUpperCase());
            
            smppClient = SmppClient.builder()
                    .host(properties.getHost())
                    .port(properties.getPort())
                    .systemId(properties.getSystemId())
                    .password(properties.getPassword())
                    .bindType(bindType)
                    .handler(handler)
                    .windowSize(properties.getWindowSize())
                    .connectTimeout(properties.getConnectTimeout())
                    .requestTimeout(properties.getRequestTimeout())
                    .build();
            
            sseService.log(String.format("SMPP Client configured for host=%s, port=%d, systemId=%s, bindType=%s",
                    properties.getHost(), properties.getPort(), properties.getSystemId(), bindType));
        } catch (Exception e) {
            log.error("Failed to setup SMPP Client", e);
            sseService.log("Error building SMPP client structure: " + e.getMessage());
        }
    }

    public synchronized void connect() {
        if ("CONNECTED".equals(connectionStatus) || "CONNECTING".equals(connectionStatus)) {
            sseService.log("Connect requested but already connected or connecting. Current status: " + connectionStatus);
            return;
        }

        desiredStateConnected.set(true);
        updateStatus("CONNECTING");
        sseService.log("Connecting to SMSC at " + properties.getHost() + ":" + properties.getPort() + "...");

        try {
            if (smppClient == null) {
                setupSmppClient();
            }
            
            SmppClientSession session = smppClient.connect();
            sessionRef.set(session);
            reconnectAttempts = 0;
            // Note: The status will be updated to CONNECTED once handler.sessionBound is triggered.
        } catch (Exception e) {
            log.error("Failed to connect to SMSC", e);
            updateStatus("DISCONNECTED");
            sseService.log("Connection attempt failed: " + e.getMessage());
            
            // Clean up session reference
            sessionRef.set(null);
        }
    }

    public synchronized void disconnect() {
        desiredStateConnected.set(false);
        sseService.log("Disconnect requested. Closing SMPP Session...");
        
        SmppClientSession session = sessionRef.getAndSet(null);
        if (session != null) {
            try {
                session.unbind();
                session.close();
                sseService.log("SMPP Session closed cleanly.");
            } catch (Exception e) {
                log.error("Error unbinding/closing SMPP session", e);
                sseService.log("Error during session teardown: " + e.getMessage());
            }
        }
        updateStatus("DISCONNECTED");
    }

    public void updateConnectionState(boolean bound) {
        if (bound) {
            updateStatus("CONNECTED");
            sseService.log("SMPP Session is active and bound as TRANSCEIVER.");
        } else {
            updateStatus("DISCONNECTED");
            sseService.log("SMPP Session is disconnected.");
            sessionRef.set(null);
        }
    }

    private void updateStatus(String status) {
        this.connectionStatus = status;
        sseService.broadcast("status", status);
    }

    private void triggerConnectAsync() {
        Thread thread = new Thread(this::connect, "smpp-connect-thread");
        thread.setDaemon(true);
        thread.start();
    }

    @Scheduled(fixedDelay = 10000) // Poll every 10 seconds
    public void monitorConnection() {
        if (desiredStateConnected.get() && "DISCONNECTED".equals(connectionStatus)) {
            if (reconnectAttempts < properties.getMaxReconnectAttempts()) {
                reconnectAttempts++;
                sseService.log(String.format("Self-Healing: Reconnection attempt %d of %d starting...", 
                        reconnectAttempts, properties.getMaxReconnectAttempts()));
                triggerConnectAsync();
            } else {
                sseService.log("Max reconnection attempts reached. Self-healing paused. Click 'Connect' on UI to retry manually.");
            }
        }
    }

    // Outbound send methods
    public SmsMessage sendSms(String destination, String text) {
        return sendSms(properties.getSourceAddress(), destination, text, properties.getSourceTon(), properties.getSourceNpi());
    }

    public SmsMessage sendSms(String source, String destination, String text, byte sourceTon, byte sourceNpi) {
        sseService.log("Queuing outbound message to " + destination + ": " + truncateText(text));

        // Create Database Entry
        SmsMessage smsMessage = SmsMessage.builder()
                .source(source)
                .destination(destination)
                .text(text)
                .status("PENDING")
                .direction("OUTBOUND")
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .build();
        
        smsMessage = messageRepository.save(smsMessage);
        sseService.broadcast("message", smsMessage);

        SmppClientSession session = sessionRef.get();
        if (session == null || !"CONNECTED".equals(connectionStatus)) {
            smsMessage.setStatus("FAILED");
            smsMessage.setErrorMessage("SMPP Client is not connected to SMSC.");
            messageRepository.save(smsMessage);
            sseService.log("Error: SMS dispatch failed. Client is currently disconnected.");
            sseService.broadcast("message", smsMessage);
            broadcastMetrics();
            return smsMessage;
        }

        try {
            // Encode the source and destination numbers
            Address sourceAddress = new Address(sourceTon, sourceNpi, source);
            Address destAddress = new Address(properties.getDefaultDestTon(), properties.getDefaultDestNpi(), destination);

            // Construct SubmitSm PDU
            SubmitSm submitSm = SubmitSm.builder()
                    .sourceAddress(sourceAddress)
                    .destAddress(destAddress)
                    .shortMessage(SmppCharset.encodeGsm7(text))
                    .dataCoding(DataCoding.DEFAULT)
                    .registeredDelivery(RegisteredDelivery.SMSC_DELIVERY_RECEIPT_REQUESTED)
                    .build();

            sseService.log("Submitting SubmitSm PDU to SMSC...");
            SubmitSmResp response = session.submitSm(submitSm, Duration.ofSeconds(5));
            
            String messageId = response.messageId();
            sseService.log("SMS submitted successfully! SMSC returned Message ID: " + messageId);

            smsMessage.setMessageId(messageId);
            smsMessage.setStatus("SENT");
            smsMessage.setUpdatedAt(LocalDateTime.now());
            messageRepository.save(smsMessage);
            
            sseService.broadcast("message", smsMessage);
            broadcastMetrics();

        } catch (Exception e) {
            log.error("Failed to submit SMS message", e);
            smsMessage.setStatus("FAILED");
            smsMessage.setErrorMessage(e.getMessage());
            smsMessage.setUpdatedAt(LocalDateTime.now());
            messageRepository.save(smsMessage);
            
            sseService.log("Submission failed with error: " + e.getMessage());
            sseService.broadcast("message", smsMessage);
            broadcastMetrics();
        }

        return smsMessage;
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

    private String truncateText(String text) {
        if (text == null) return "";
        return text.length() > 30 ? text.substring(0, 27) + "..." : text;
    }

    @PreDestroy
    public void cleanup() {
        disconnect();
    }
}
