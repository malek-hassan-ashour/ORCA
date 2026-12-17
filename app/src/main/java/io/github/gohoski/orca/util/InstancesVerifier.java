/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 */
package io.github.gohoski.orca.util;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import cc.nnproject.json.JSON;
import cc.nnproject.json.JSONArray;
import cc.nnproject.json.JSONObject;

/**
 * Cryptographic verification and URL/schema validation for ORCA remote instance lists.
 * Uses ECDSA P-256 (SHA256withECDSA, available on Android API 24+) over exact response bytes
 * before parsing JSON or mutating active configuration.
 */
public final class InstancesVerifier {

    /**
     * X.509 SPKI DER Base64-encoded ECDSA P-256 public key.
     * The repository owner should generate an offline EC P-256 keypair via tools/sign_instances.sh
     * and replace this public key before publishing signed instances.json releases.
     */
    public static final String DEFAULT_PUBLIC_KEY_BASE64 =
            "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEYehYxS+rpIPIdRL9mYVEAk4KF5dPr7se/NknAo2BG5viAwQKlnJ1QXElM9zAHGbpDQh4U2rCiTTf7863YT9CGA==";

    public static final String SIGNATURE_ALGORITHM = "SHA256withECDSA";
    public static final int MAX_URL_LENGTH = 512;

    private InstancesVerifier() {}

    public static class VerificationException extends Exception {
        public VerificationException(String message) {
            super(message);
        }

        public VerificationException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    public static class VerifiedInstancesPayload {
        public final long version;
        public final boolean versionDeclared;
        public final List<String> invidious;
        public final List<String> yt2009;
        public final List<String> piped;
        public final List<String> typetype;
        public final List<String> ytapilegacy;

        public VerifiedInstancesPayload(
                long version,
                List<String> invidious,
                List<String> yt2009,
                List<String> piped,
                List<String> typetype,
                List<String> ytapilegacy) {
            this(version, true, invidious, yt2009, piped, typetype, ytapilegacy);
        }

        public VerifiedInstancesPayload(
                long version,
                boolean versionDeclared,
                List<String> invidious,
                List<String> yt2009,
                List<String> piped,
                List<String> typetype,
                List<String> ytapilegacy) {
            this.version = version;
            this.versionDeclared = versionDeclared;
            this.invidious = invidious;
            this.yt2009 = yt2009;
            this.piped = piped;
            this.typetype = typetype;
            this.ytapilegacy = ytapilegacy;
        }

        public int totalInstancesCount() {
            return invidious.size() + yt2009.size() + piped.size() + typetype.size() + ytapilegacy.size();
        }
    }

    public static PublicKey decodeDefaultPublicKey() throws VerificationException {
        return decodePublicKey(DEFAULT_PUBLIC_KEY_BASE64);
    }

    public static PublicKey decodePublicKey(String base64Spki) throws VerificationException {
        if (base64Spki == null || base64Spki.trim().length() == 0) {
            throw new VerificationException("Missing instance verification public key");
        }
        try {
            byte[] der = decodeBase64(base64Spki);
            X509EncodedKeySpec spec = new X509EncodedKeySpec(der);
            KeyFactory kf = KeyFactory.getInstance("EC");
            return kf.generatePublic(spec);
        } catch (Exception e) {
            throw new VerificationException("Invalid EC public key", e);
        }
    }

    /**
     * Validates that the user-configured updater URL uses HTTPS only, has a valid host, and contains no whitespace.
     */
    public static String validateUpdaterUrl(String url) throws VerificationException {
        return validateFeedUrl(url, true);
    }

    /**
     * Validates a feed URL. The user-configured updater URL must use HTTPS. The compiled-in upstream
     * community fallback feed only serves cleartext HTTP, so it is validated with requireHttps = false;
     * host, length and character checks still apply.
     */
    public static String validateFeedUrl(String url, boolean requireHttps) throws VerificationException {
        if (url == null) {
            throw new VerificationException("Updater URL is missing");
        }
        String trimmed = url.trim();
        if (trimmed.length() == 0 || trimmed.length() > MAX_URL_LENGTH) {
            throw new VerificationException("Updater URL length is invalid");
        }
        if (containsWhitespaceOrControl(trimmed)) {
            throw new VerificationException("Updater URL contains invalid characters");
        }
        String lower = trimmed.toLowerCase(Locale.US);
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) {
            throw new VerificationException("Instance updater URL must use HTTP or HTTPS");
        }
        if (requireHttps && !lower.startsWith("https://")) {
            throw new VerificationException("Instance updater URL must use HTTPS");
        }
        try {
            URI uri = URI.create(trimmed);
            String scheme = uri.getScheme();
            if (scheme == null) {
                throw new VerificationException("Updater URL host is invalid");
            }
            boolean https = "https".equalsIgnoreCase(scheme);
            boolean http = "http".equalsIgnoreCase(scheme);
            if (!https && !http) {
                throw new VerificationException("Unsupported updater URL scheme");
            }
            if (requireHttps && !https) {
                throw new VerificationException("Instance updater URL must use HTTPS");
            }
            if (uri.getHost() == null || uri.getHost().trim().length() == 0) {
                throw new VerificationException("Updater URL host is invalid");
            }
            return trimmed;
        } catch (VerificationException e) {
            throw e;
        } catch (Exception e) {
            throw new VerificationException("Updater URL is malformed", e);
        }
    }

    /**
     * Builds the detached signature URL for a validated updater URL (<url>.sig).
     */
    public static String buildSignatureUrl(String updaterUrl) throws VerificationException {
        return buildSignatureUrl(updaterUrl, true);
    }

    /**
     * Builds the detached signature URL for a feed URL validated with the given HTTPS requirement.
     */
    public static String buildSignatureUrl(String updaterUrl, boolean requireHttps) throws VerificationException {
        String valid = validateFeedUrl(updaterUrl, requireHttps);
        int queryIdx = valid.indexOf('?');
        if (queryIdx >= 0) {
            return valid.substring(0, queryIdx) + ".sig" + valid.substring(queryIdx);
        }
        return valid + ".sig";
    }

    /**
     * Validates a single backend instance URL (http/https only, valid host, sane length, no whitespace/control chars).
     */
    public static String validateInstanceUrl(String rawUrl) throws VerificationException {
        if (rawUrl == null) {
            throw new VerificationException("Instance entry is null");
        }
        if (rawUrl.length() == 0 || rawUrl.length() > MAX_URL_LENGTH) {
            throw new VerificationException("Instance URL length out of range");
        }
        if (containsWhitespaceOrControl(rawUrl)) {
            throw new VerificationException("Instance URL contains whitespace or control characters");
        }
        String lower = rawUrl.toLowerCase(Locale.US);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            throw new VerificationException("Instance URL must start with http:// or https://");
        }
        try {
            URI uri = URI.create(rawUrl);
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (scheme == null || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))) {
                throw new VerificationException("Unsupported instance URL scheme");
            }
            if (host == null || host.trim().length() == 0) {
                throw new VerificationException("Instance URL has no host");
            }
            String result = rawUrl;
            while (result.endsWith("/")) {
                result = result.substring(0, result.length() - 1);
            }
            return result;
        } catch (VerificationException e) {
            throw e;
        } catch (Exception e) {
            throw new VerificationException("Malformed instance URL", e);
        }
    }

    /**
     * Validates a backend entry string. Piped allows "apiBaseUrl,proxyUrl" pairs; others allow one URL.
     */
    public static String validateInstanceEntry(String entry, boolean allowCommaProxy) throws VerificationException {
        if (entry == null || entry.length() == 0 || entry.length() > MAX_URL_LENGTH) {
            throw new VerificationException("Invalid instance entry");
        }
        if (containsWhitespaceOrControl(entry)) {
            throw new VerificationException("Instance entry contains whitespace or control characters");
        }
        if (!allowCommaProxy) {
            if (entry.indexOf(',') >= 0) {
                throw new VerificationException("Unexpected comma in instance URL");
            }
            return validateInstanceUrl(entry);
        }
        String[] parts = entry.split(",", -1);
        if (parts.length > 2) {
            throw new VerificationException("Invalid Piped instance format");
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            String clean = validateInstanceUrl(parts[i]);
            if (i > 0) sb.append(",");
            sb.append(clean);
        }
        return sb.toString();
    }

    /**
     * Verifies a detached ECDSA P-256 signature over the exact response payload bytes.
     */
    public static boolean verifySignature(byte[] payloadBytes, String signatureBase64, PublicKey publicKey) {
        if (payloadBytes == null || payloadBytes.length == 0
                || signatureBase64 == null || signatureBase64.trim().length() == 0
                || publicKey == null) {
            return false;
        }
        try {
            byte[] sigBytes = decodeBase64(signatureBase64);
            if (sigBytes.length == 0) return false;
            Signature verifier = Signature.getInstance(SIGNATURE_ALGORITHM);
            verifier.initVerify(publicKey);
            verifier.update(payloadBytes);
            return verifier.verify(sigBytes);
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Verifies signature over exact JSON bytes BEFORE parsing or applying anything,
     * checks monotonic version/timestamp rollback protection, and validates every URL entry atomically.
     */
    public static VerifiedInstancesPayload parseAndVerifyPayload(
            byte[] jsonBytes,
            String signatureBase64,
            PublicKey publicKey,
            long currentVersion) throws VerificationException {
        if (jsonBytes == null || jsonBytes.length == 0) {
            throw new VerificationException("Empty instance list response");
        }
        if (signatureBase64 == null || signatureBase64.trim().length() == 0) {
            throw new VerificationException("Missing detached signature (.sig)");
        }
        if (!verifySignature(jsonBytes, signatureBase64, publicKey)) {
            throw new VerificationException("Invalid instance list signature");
        }

        String jsonString = new String(jsonBytes, StandardCharsets.UTF_8);
        return parseAndValidateJson(jsonString, currentVersion, true);
    }

    /**
     * Parses an unsigned instance feed. Used for community feeds that publish no detached .sig
     * (the upstream notPipe feed carries none). The payload still gets full URL/schema validation,
     * and a payload that carries a version older than the one already applied is rejected.
     * A feed with no usable Invidious/yt2009/Piped/TypeType entries is rejected so that an empty
     * published list can never wipe the instances the app is already using.
     */
    public static VerifiedInstancesPayload parseUnsignedFeed(byte[] jsonBytes, long currentVersion)
            throws VerificationException {
        if (jsonBytes == null || jsonBytes.length == 0) {
            throw new VerificationException("Empty instance list response");
        }
        String jsonString = new String(jsonBytes, StandardCharsets.UTF_8);
        VerifiedInstancesPayload payload = parseAndValidateJson(jsonString, 0L, false);
        if (payload.invidious.isEmpty() && payload.yt2009.isEmpty()
                && payload.piped.isEmpty() && payload.typetype.isEmpty()) {
            throw new VerificationException("Feed contains no usable backend instances");
        }
        if (payload.versionDeclared && payload.version > 0L && currentVersion > 0L
                && payload.version < currentVersion) {
            throw new VerificationException("Rejected older instance list version ("
                    + payload.version + " < " + currentVersion + ")");
        }
        return payload;
    }

    /**
     * Parses a trusted local bundled JSON snapshot (res/raw/default_instances.json).
     */
    public static VerifiedInstancesPayload parseBundledFallback(String jsonString) throws VerificationException {
        return parseAndValidateJson(jsonString, 0L, false);
    }

    private static VerifiedInstancesPayload parseAndValidateJson(
            String jsonString,
            long currentVersion,
            boolean enforceRollbackCheck) throws VerificationException {
        if (jsonString == null || jsonString.trim().length() == 0) {
            throw new VerificationException("Empty JSON payload");
        }
        try {
            JSONObject obj = JSON.getObject(jsonString);
            long payloadVersion = 0L;
            boolean versionDeclared = false;
            if (obj.has("version")) {
                payloadVersion = obj.getLong("version", 0L);
                versionDeclared = true;
            } else if (obj.has("timestamp")) {
                payloadVersion = obj.getLong("timestamp", 0L);
                versionDeclared = true;
            }
            if (enforceRollbackCheck) {
                if (payloadVersion <= 0L) {
                    throw new VerificationException("Missing or invalid payload version/timestamp");
                }
                if (payloadVersion < currentVersion) {
                    throw new VerificationException("Rejected older instance list version (" + payloadVersion + " < " + currentVersion + ")");
                }
            } else if (payloadVersion <= 0L) {
                payloadVersion = 1L;
            }

            List<String> invidious = extractValidatedList(obj, "invidious", false, false);
            List<String> yt2009 = extractValidatedList(obj, "yt2009", false, false);
            List<String> piped = extractValidatedList(obj, "piped", false, true);
            List<String> typetype = extractValidatedList(obj, "typetype", false, false);
            List<String> ytapilegacy = extractValidatedList(obj, "ytapilegacy", false, false);

            VerifiedInstancesPayload payload = new VerifiedInstancesPayload(
                    payloadVersion, versionDeclared, invidious, yt2009, piped, typetype, ytapilegacy);
            if (payload.totalInstancesCount() == 0) {
                throw new VerificationException("Verified payload contains zero usable instances");
            }
            return payload;
        } catch (VerificationException e) {
            throw e;
        } catch (Exception e) {
            throw new VerificationException("Failed to parse verified instance JSON", e);
        }
    }

    private static List<String> extractValidatedList(
            JSONObject obj,
            String key,
            boolean required,
            boolean allowCommaProxy) throws VerificationException {
        List<String> out = new ArrayList<String>();
        JSONArray arr = obj.getNullableArray(key);
        if (arr == null) {
            if (required) {
                throw new VerificationException("Missing required instance array: " + key);
            }
            return out;
        }
        for (int i = 0; i < arr.size(); i++) {
            String raw = arr.getString(i, null);
            String clean = validateInstanceEntry(raw, allowCommaProxy);
            if (!out.contains(clean)) {
                out.add(clean);
            }
        }
        return out;
    }

    private static boolean containsWhitespaceOrControl(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c <= 0x20 || c == 0x7F) {
                return true;
            }
        }
        return false;
    }

    /**
     * Pure-Java RFC 4648 Base64 decoder (ignores whitespace/newlines) compatible with API 24 and pure JVM tests.
     */
    public static byte[] decodeBase64(String input) {
        if (input == null) return new byte[0];
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int buffer = 0;
        int bitsLeft = 0;
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == ' ' || c == '\n' || c == '\r' || c == '\t') continue;
            if (c == '=') break;
            int val;
            if (c >= 'A' && c <= 'Z') val = c - 'A';
            else if (c >= 'a' && c <= 'z') val = c - 'a' + 26;
            else if (c >= '0' && c <= '9') val = c - '0' + 52;
            else if (c == '+') val = 62;
            else if (c == '/') val = 63;
            else throw new IllegalArgumentException("Invalid Base64 character: " + c);

            buffer = (buffer << 6) | val;
            bitsLeft += 6;
            if (bitsLeft >= 8) {
                bitsLeft -= 8;
                out.write((buffer >> bitsLeft) & 0xFF);
            }
        }
        return out.toByteArray();
    }
}
