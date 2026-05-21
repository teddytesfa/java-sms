package com.zemen.eshare.smpp.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Data
@Component
@ConfigurationProperties(prefix = "smpp")
public class SmppProperties {
    private String host = "localhost";
    private int port = 2775;
    private String systemId = "smppclient1";
    private String password = "password";
    private String bindType = "TRANSCEIVER"; // TRANSCEIVER, TRANSMITTER, RECEIVER
    private int windowSize = 10;
    private Duration connectTimeout = Duration.ofSeconds(10);
    private Duration requestTimeout = Duration.ofSeconds(30);
    
    // Address defaults
    private String sourceAddress = "12345";
    private byte sourceTon = 3;  // TON=3 (Shortcode)
    private byte sourceNpi = 0;  // NPI=0
    
    private byte defaultDestTon = 1; // TON=1 (International/MSISDN)
    private byte defaultDestNpi = 1; // NPI=1
    
    // Custom reconnection parameters
    private int reconnectDelaySeconds = 5;
    private int maxReconnectAttempts = 15;
}
