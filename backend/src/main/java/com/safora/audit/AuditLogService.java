package com.safora.audit;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

@Service
public class AuditLogService {

    private final AuditLogRepository auditLogRepository;

    public AuditLogService(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    @Transactional
    public void record(UUID actorId, AuditAction action, UUID targetUserId, UUID shopId,
                       Map<String, Object> metadata, String ipAddress) {
        auditLogRepository.save(new AuditLog(actorId, action, targetUserId, shopId, metadata, ipAddress));
    }
}
