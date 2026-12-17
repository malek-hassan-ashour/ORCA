/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 */
package io.github.gohoski.orca;

import org.junit.Before;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.util.Arrays;
import java.util.Base64;

import io.github.gohoski.orca.config.Config;
import io.github.gohoski.orca.util.InstancesUpdater;
import io.github.gohoski.orca.util.InstancesVerifier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Pure JVM unit tests for ECDSA P-256 signature verification, rollback protection,
 * URL/schema validation, and atomic config updates in InstancesVerifier / InstancesUpdater.
 */
public class InstancesVerifierTest {

    private KeyPair keyPair;

    @Before
    public void setUp() throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
        kpg.initialize(new ECGenParameterSpec("secp256r1"));
        keyPair = kpg.generateKeyPair();
    }

    private String sign(byte[] payload) throws Exception {
        Signature signer = Signature.getInstance(InstancesVerifier.SIGNATURE_ALGORITHM);
        signer.initSign(keyPair.getPrivate());
        signer.update(payload);
        return Base64.getEncoder().encodeToString(signer.sign());
    }

    private Config createInitialConfig(long version) {
        Config cfg = new Config();
        cfg.setInvidiousInstances(Arrays.asList("https://initial.invidious.example"));
        cfg.setYtApiLegacyInstances(Arrays.asList("http://45.132.96.44:2823"));
        cfg.setInstancesVersion(version);
        return cfg;
    }

    @Test
    public void validSignedPayload_isAcceptedAndAppliedAtomically() throws Exception {
        String json = "{\"version\":2,"
                + "\"invidious\":[\"https://inv.example/\"],"
                + "\"piped\":[\"https://pipedapi.example/,https://pipedproxy.example\"],"
                + "\"yt2009\":[],"
                + "\"typetype\":[],"
                + "\"ytapilegacy\":[\"http://45.132.96.44:2823\"]}";
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        String sig = sign(bytes);

        Config cfg = createInitialConfig(1L);
        InstancesVerifier.VerifiedInstancesPayload applied =
                InstancesUpdater.verifyAndApply(bytes, sig, keyPair.getPublic(), cfg);

        assertEquals(2L, applied.version);
        assertEquals(2L, cfg.getInstancesVersion());
        assertEquals(Arrays.asList("https://inv.example"), cfg.getInvidiousInstances());
        assertEquals(Arrays.asList("https://pipedapi.example,https://pipedproxy.example"), cfg.getPipedInstances());
        assertEquals(Arrays.asList("http://45.132.96.44:2823"), cfg.getYtApiLegacyInstances());
        assertTrue(cfg.getLastUpdate() > 0L);
    }

    @Test
    public void badSignature_isRejectedWithoutMutatingConfig() throws Exception {
        String json = "{\"version\":2,\"invidious\":[\"https://attacker.example\"]}";
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);

        KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
        kpg.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair otherKey = kpg.generateKeyPair();
        Signature signer = Signature.getInstance(InstancesVerifier.SIGNATURE_ALGORITHM);
        signer.initSign(otherKey.getPrivate());
        signer.update(bytes);
        String wrongSig = Base64.getEncoder().encodeToString(signer.sign());

        Config cfg = createInitialConfig(1L);
        try {
            InstancesUpdater.verifyAndApply(bytes, wrongSig, keyPair.getPublic(), cfg);
            fail("Expected VerificationException for wrong signature");
        } catch (InstancesVerifier.VerificationException expected) {
            assertEquals(1L, cfg.getInstancesVersion());
            assertEquals(Arrays.asList("https://initial.invidious.example"), cfg.getInvidiousInstances());
        }
    }

    @Test
    public void tamperedPayloadBody_isRejectedWithoutMutatingConfig() throws Exception {
        String original = "{\"version\":2,\"invidious\":[\"https://legit.example\"]}";
        byte[] originalBytes = original.getBytes(StandardCharsets.UTF_8);
        String sig = sign(originalBytes);

        byte[] tamperedBytes = "{\"version\":2,\"invidious\":[\"https://evil.example\"]}".getBytes(StandardCharsets.UTF_8);
        Config cfg = createInitialConfig(1L);

        try {
            InstancesUpdater.verifyAndApply(tamperedBytes, sig, keyPair.getPublic(), cfg);
            fail("Expected VerificationException for tampered body");
        } catch (InstancesVerifier.VerificationException expected) {
            assertEquals(Arrays.asList("https://initial.invidious.example"), cfg.getInvidiousInstances());
        }
    }

    @Test
    public void missingSignature_isRejected() {
        byte[] bytes = "{\"version\":2,\"invidious\":[\"https://legit.example\"]}".getBytes(StandardCharsets.UTF_8);
        Config cfg = createInitialConfig(1L);

        try {
            InstancesUpdater.verifyAndApply(bytes, "   ", keyPair.getPublic(), cfg);
            fail("Expected VerificationException for empty signature");
        } catch (InstancesVerifier.VerificationException expected) {
            assertEquals(Arrays.asList("https://initial.invidious.example"), cfg.getInvidiousInstances());
        }
    }

    @Test
    public void olderPayloadVersion_isRejectedForRollbackProtection() throws Exception {
        String olderJson = "{\"version\":4,\"invidious\":[\"https://stale.example\"]}";
        byte[] bytes = olderJson.getBytes(StandardCharsets.UTF_8);
        String sig = sign(bytes);

        Config cfg = createInitialConfig(5L);
        try {
            InstancesUpdater.verifyAndApply(bytes, sig, keyPair.getPublic(), cfg);
            fail("Expected VerificationException for rollback payload");
        } catch (InstancesVerifier.VerificationException expected) {
            assertEquals(5L, cfg.getInstancesVersion());
            assertEquals(Arrays.asList("https://initial.invidious.example"), cfg.getInvidiousInstances());
        }
    }

    @Test
    public void invalidInstanceEntry_rejectsEntirePayloadAtomically() throws Exception {
        String badJson = "{\"version\":3,"
                + "\"invidious\":[\"https://valid.example\"],"
                + "\"ytapilegacy\":[\"https://bad host/path\"]}";
        byte[] bytes = badJson.getBytes(StandardCharsets.UTF_8);
        String sig = sign(bytes);

        Config cfg = createInitialConfig(1L);
        try {
            InstancesUpdater.verifyAndApply(bytes, sig, keyPair.getPublic(), cfg);
            fail("Expected VerificationException when any instance URL is invalid");
        } catch (InstancesVerifier.VerificationException expected) {
            assertEquals(1L, cfg.getInstancesVersion());
            assertEquals(Arrays.asList("https://initial.invidious.example"), cfg.getInvidiousInstances());
        }
    }

    @Test
    public void updaterUrl_enforcesHttpsOnlyAndAppendsSigBeforeQuery() throws Exception {
        assertEquals(
                Config.DEFAULT_INSTANCES_UPDATE_URL,
                InstancesVerifier.validateUpdaterUrl(" " + Config.DEFAULT_INSTANCES_UPDATE_URL + " "));
        assertEquals(
                "https://example.org/instances.json.sig?v=2",
                InstancesVerifier.buildSignatureUrl("https://example.org/instances.json?v=2"));

        String[] invalidUrls = new String[] {
                null,
                "",
                "http://144.31.189.129/notPipe.json",
                "http://example.org/instances.json",
                "https://",
                "https://bad host.org/instances.json",
                "ftp://example.org/instances.json"
        };
        for (String bad : invalidUrls) {
            try {
                InstancesVerifier.validateUpdaterUrl(bad);
                fail("Should reject updater URL: " + bad);
            } catch (InstancesVerifier.VerificationException expected) {
                // Expected
            }
        }

        assertFalse(InstancesVerifier.verifySignature(new byte[0], "AAAA", keyPair.getPublic()));
        assertTrue(InstancesVerifier.decodeDefaultPublicKey() != null);
    }

    @Test
    public void bundledFallbackParser_acceptsValidSnapshotAndRejectsEmptyPayload() throws Exception {
        InstancesVerifier.VerifiedInstancesPayload snapshot = InstancesVerifier.parseBundledFallback(
                "{\"version\":1,\"ytapilegacy\":[\"http://45.132.96.44:2823\"]}");
        assertEquals(1L, snapshot.version);
        assertEquals(Arrays.asList("http://45.132.96.44:2823"), snapshot.ytapilegacy);

        try {
            InstancesVerifier.parseBundledFallback("{\"version\":1,\"invidious\":[]}");
            fail("Expected exception for zero instances");
        } catch (InstancesVerifier.VerificationException expected) {
            // Expected
        }
    }

    @Test
    public void unsignedFeed_acceptsVersionlessCommunityFeedAndRejectsUnusableOnes() throws Exception {
        byte[] communityFeed = ("{\"invidious\":[\"http://inv.example:3000\"],"
                + "\"yt2009\":[\"http://yt.example\"],\"piped\":[],"
                + "\"typetype\":[],\"ytapilegacy\":[]}").getBytes(StandardCharsets.UTF_8);
        InstancesVerifier.VerifiedInstancesPayload payload =
                InstancesVerifier.parseUnsignedFeed(communityFeed, 5L);
        assertEquals(2, payload.totalInstancesCount());
        assertFalse(payload.versionDeclared);

        try {
            InstancesVerifier.parseUnsignedFeed(
                    ("{\"version\":2,\"invidious\":[],\"yt2009\":[],\"piped\":[],"
                            + "\"typetype\":[],\"ytapilegacy\":[\"http://45.132.96.44:2823\"]}")
                            .getBytes(StandardCharsets.UTF_8), 1L);
            fail("Expected rejection of a feed with no usable backend instances");
        } catch (InstancesVerifier.VerificationException expected) {
            // Expected: an empty published list must never wipe working instances
        }

        try {
            InstancesVerifier.parseUnsignedFeed(
                    "{\"version\":1,\"invidious\":[\"http://inv.example:3000\"]}"
                            .getBytes(StandardCharsets.UTF_8), 4L);
            fail("Expected rollback rejection for a declared older version");
        } catch (InstancesVerifier.VerificationException expected) {
            // Expected
        }
    }
}
