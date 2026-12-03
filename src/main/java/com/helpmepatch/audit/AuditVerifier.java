package com.helpmepatch.audit;

import com.helpmepatch.domain.AuditEntry;
import com.helpmepatch.repo.AuditRepository;
import org.springframework.stereotype.Service;

@Service
public class AuditVerifier {
    private final AuditRepository auditRepo;

    public AuditVerifier(AuditRepository auditRepo) {
        this.auditRepo = auditRepo;
    }

    public AuditVerifyResult verify(String sessionId) {
        int expectedSeq = 1;
        String expectedPrev = HashChain.genesis(sessionId);
        for (AuditEntry entry : auditRepo.list(sessionId)) {
            if (entry.sessionSeq() != expectedSeq) {
                return new AuditVerifyResult(false, entry.sessionSeq());
            }
            if (!entry.prevHash().equals(expectedPrev)) {
                return new AuditVerifyResult(false, entry.sessionSeq());
            }
            String recomputed = HashChain.entryHash(entry.prevHash(), entry.sessionId(),
                entry.sessionSeq(), entry.runId(), entry.stepId(), entry.actor(), entry.role(),
                entry.via(), entry.eventType(), entry.payloadText());
            if (!recomputed.equals(entry.entryHash())) {
                return new AuditVerifyResult(false, entry.sessionSeq());
            }
            expectedPrev = entry.entryHash();
            expectedSeq++;
        }
        return new AuditVerifyResult(true, null);
    }
}
