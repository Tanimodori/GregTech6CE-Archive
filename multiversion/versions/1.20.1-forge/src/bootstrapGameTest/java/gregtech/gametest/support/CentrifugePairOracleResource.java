package gregtech.gametest.support;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.zip.GZIPInputStream;

/**
 * TEST-ONLY DRAFT. No game/loader dependency and no directory/environment discovery.
 * Install only into a platform's bootstrapGameTest source set after separate admission.
 * This frozen payload is a Forge 1.20.1 oracle, not a NeoForge raw-row baseline.
 */
public final class CentrifugePairOracleResource {
    public enum Profile { FORGE_1_20_1, NEOFORGE_1_21_1 }

    private static final String FORGE_RESOURCE =
            "/gregtech/gametest/oracles/forge-1.20.1/centrifuge-pair-oracle-v1.json.gz";
    private static final long RAW_BYTES = 1_213_704L;
    private static final String RAW_SHA256 = "9b190a68efe48425b3c06b516190bd26d18ffee84c46b95bd63bfbed27bb5656";
    private static final long GZIP_BYTES = 49_094L;
    private static final String GZIP_SHA256 = "da91718df8988dd24739ce8dfe01efdb18dc4a176b1484e528eff5de3bfc2bc6";
    private static final long MAX_GZIP_BYTES = 262_144L;
    private static final long MAX_RAW_BYTES = 2_097_152L;
    private static final long MAX_ADMISSION_BYTES = 1_048_576L;

    private CentrifugePairOracleResource() {}

    /**
     * Caller may construct this only AFTER checking its explicit admission's
     * nonce, execution commit, source/test hashes, and the admitted fixture path.
     * admissionSha256 is that already-validated admission byte digest, not a new
     * unchecked value read inside this helper. The helper independently rechecks
     * admission bytes plus the exact fixed oracle bytes and size.
     */
    public record ExplicitAdmission(Path admissionPath, String admissionSha256, Path fixturePath) {
        public ExplicitAdmission {
            Objects.requireNonNull(admissionPath, "explicit admission path");
            Objects.requireNonNull(fixturePath, "explicit fixture path");
            if (admissionSha256 == null || !admissionSha256.matches("[0-9a-f]{64}"))
                throw new IllegalArgumentException("full verified admission SHA-256 required");
        }
    }

    public record Loaded(byte[] json, Profile profile, String origin,
                         long compressedBytes, String compressedSha256,
                         long rawBytes, String rawSha256) {
        public Loaded { json = json.clone(); }
        @Override public byte[] json() { return json.clone(); }
    }

    /**
     * Explicit admission wins. If supplied but invalid, fail; NEVER silently
     * fall back to a packaged resource. Only a null admission selects resources.
     * No System properties, environment variables, cwd guesses, or network reads.
     */
    public static Loaded load(Profile profile, ExplicitAdmission admission) throws IOException {
        Objects.requireNonNull(profile, "explicit platform profile");
        if (profile != Profile.FORGE_1_20_1)
            throw new IOException("NeoForge oracle not admitted: independent platform-specific baseline and codec required");
        if (admission != null) {
            Path admissionPath = regularUnsymbolicFile(admission.admissionPath());
            long admissionBytes = Files.size(admissionPath);
            byte[] metadata;
            try (InputStream input = Files.newInputStream(admissionPath)) {
                metadata = readExactBounded(input, admissionBytes, MAX_ADMISSION_BYTES, "explicit admission");
            }
            requireHash(metadata, admission.admissionSha256(), "explicit admission");
            Path fixturePath = regularUnsymbolicFile(admission.fixturePath());
            byte[] json;
            try (InputStream input = Files.newInputStream(fixturePath)) {
                json = readExactBounded(input, RAW_BYTES, MAX_RAW_BYTES, "external oracle");
            }
            requireHash(json, RAW_SHA256, "external oracle");
            return new Loaded(json, profile, "EXPLICIT_ADMISSION_EXTERNAL_FIXTURE", 0L, null, RAW_BYTES, RAW_SHA256);
        }
        byte[] gzip;
        try (InputStream input = CentrifugePairOracleResource.class.getResourceAsStream(FORGE_RESOURCE)) {
            if (input == null) throw new IOException("missing Forge bootstrapGameTest oracle resource: " + FORGE_RESOURCE);
            gzip = readExactBounded(input, GZIP_BYTES, MAX_GZIP_BYTES, "compressed oracle resource");
        }
        // Authenticate the exact compressed bytes BEFORE a decompressor sees them.
        requireHash(gzip, GZIP_SHA256, "compressed oracle resource");
        byte[] json;
        try (InputStream input = new GZIPInputStream(new ByteArrayInputStream(gzip))) {
            json = readExactBounded(input, RAW_BYTES, MAX_RAW_BYTES, "decoded oracle resource");
        }
        requireHash(json, RAW_SHA256, "decoded oracle resource");
        return new Loaded(json, profile, "FORGE_BOOTSTRAP_GAMETEST_CLASSPATH_GZIP", GZIP_BYTES, GZIP_SHA256, RAW_BYTES, RAW_SHA256);
    }

    private static Path regularUnsymbolicFile(Path path) throws IOException {
        Path absolute = path.toAbsolutePath().normalize();
        if (!Files.isRegularFile(absolute, LinkOption.NOFOLLOW_LINKS)
                || !absolute.toRealPath().equals(absolute))
            throw new IOException("explicit admission/fixture must be a regular unsymlinked file");
        return absolute;
    }

    private static byte[] readExactBounded(InputStream input, long expected, long maximum, String label) throws IOException {
        if (expected <= 0L || expected > maximum || maximum > Integer.MAX_VALUE)
            throw new IOException(label + " declared size outside fixed bound");
        ByteArrayOutputStream output = new ByteArrayOutputStream((int) Math.min(expected, 8192L));
        byte[] buffer = new byte[8192];
        long total = 0L;
        for (int read; (read = input.read(buffer)) != -1;) {
            total += read;
            if (total > expected || total > maximum) throw new IOException(label + " exceeds exact expected size/bound");
            output.write(buffer, 0, read);
        }
        if (total != expected) throw new IOException(label + " exact byte size mismatch");
        return output.toByteArray();
    }

    private static void requireHash(byte[] bytes, String expected, String label) throws IOException {
        try {
            String actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            if (!actual.equals(expected)) throw new IOException(label + " SHA-256 mismatch");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("JDK lacks required SHA-256", impossible);
        }
    }
}
