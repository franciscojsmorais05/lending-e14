package lending.issues.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Intent: a staff member wants to hand over one physical item to one student. */
public record IssueCommand(String itemCode, String staffId, String studentId) {

    public IssueCommand {
        if (itemCode == null || itemCode.isBlank()) {
            throw new IllegalArgumentException("itemCode is required");
        }
        if (staffId == null || staffId.isBlank()) {
            throw new IllegalArgumentException("staffId is required");
        }
        if (studentId == null || studentId.isBlank()) {
            throw new IllegalArgumentException("studentId is required");
        }
    }

    /** Fingerprint of the request data, used to detect a reused idempotency key with other data. */
    public String fingerprint() {
        try {
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            byte[] fingerprintBytes = sha256.digest((itemCode + "\n" + staffId + "\n" + studentId).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(fingerprintBytes);
        } catch (NoSuchAlgorithmException missingAlgorithm) {
            throw new IllegalStateException("SHA-256 is always available in the JDK", missingAlgorithm);
        }
    }
}
