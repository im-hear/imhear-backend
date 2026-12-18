import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.*;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;

/** Explicit local bootstrap only. The application never creates signing keys on startup. */
public final class GenerateMemberJwtKeys {
    public static void main(String[] args) throws Exception {
        if (args.length != 2 || !args[1].matches("[A-Za-z0-9_-]{1,64}")) {
            throw new IllegalArgumentException("Usage: java tools/GenerateMemberJwtKeys.java <directory> <key-id>");
        }
        Path directory = Path.of(args[0]).toAbsolutePath().normalize();
        Path privateFile = directory.resolve("private.pem");
        Path publicFile = directory.resolve("public.json");
        if (Files.exists(privateFile) || Files.exists(publicFile)) {
            throw new IllegalStateException("Key files already exist; use a new directory for rotation");
        }
        Files.createDirectories(directory);
        boolean posix = Files.getFileStore(directory).supportsFileAttributeView("posix");
        if (posix) {
            Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString("rwx------"));
        }
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(3072);
        var pair = generator.generateKeyPair();
        String pem = "-----BEGIN PRIVATE KEY-----\n"
                + Base64.getMimeEncoder(64, new byte[] {10})
                        .encodeToString(pair.getPrivate().getEncoded()) + "\n-----END PRIVATE KEY-----\n";
        if (posix) {
            Files.createFile(
                    privateFile, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        } else {
            Files.createFile(privateFile);
        }
        Files.writeString(privateFile, pem, StandardCharsets.UTF_8);
        var publicKey = (RSAPublicKey) pair.getPublic();
        String jwks = "{\"keys\":[{\"kty\":\"RSA\",\"use\":\"sig\",\"alg\":\"RS256\",\"kid\":\"" + args[1]
                + "\",\"n\":\"" + unsigned(publicKey.getModulus()) + "\",\"e\":\""
                + unsigned(publicKey.getPublicExponent()) + "\"}]}\n";
        Files.writeString(publicFile, jwks, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
        System.out.println("Local RSA key files created. Keep private.pem outside version control.");
    }

    private static String unsigned(BigInteger value) {
        byte[] bytes = value.toByteArray();
        if (bytes[0] == 0) {
            bytes = java.util.Arrays.copyOfRange(bytes, 1, bytes.length);
        }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
