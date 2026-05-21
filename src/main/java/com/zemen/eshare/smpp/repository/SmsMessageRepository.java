package com.zemen.eshare.smpp.repository;

import com.zemen.eshare.smpp.entity.SmsMessage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface SmsMessageRepository extends JpaRepository<SmsMessage, Long> {
    
    Optional<SmsMessage> findByMessageId(String messageId);
    
    List<SmsMessage> findTop100ByOrderByCreatedAtDesc();
    
    long countByStatus(String status);
    
    long countByDirection(String direction);
}
