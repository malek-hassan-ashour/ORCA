package io.github.gohoski.orca.util;

import android.content.Context;
import android.widget.Toast;

import java.nio.charset.StandardCharsets;
import java.security.PublicKey;

import io.github.gohoski.orca.R;
import io.github.gohoski.orca.api.Manager;
import io.github.gohoski.orca.config.Config;
import io.github.gohoski.orca.config.ConfigManager;
import io.github.gohoski.orca.http.HttpClient;
import io.github.gohoski.orca.http.HttpRequest;
import io.github.gohoski.orca.ui.Loading;

/**
 * Created by Qwen on 2026.
 * Utility class for updating API instances from a remote URL.
 * Requires HTTPS and detached ECDSA P-256 signature verification before applying changes.
 */
public class InstancesUpdater {

    private final Context context;
    private final Config config;
    private final OnInstancesUpdatedListener listener;

    public InstancesUpdater(Context context, OnInstancesUpdatedListener listener) {
        this.context = context;
        this.config = ConfigManager.getInstance().getConfig();
        this.listener = listener;
    }

    /**
     * Updates instances from the configured URL.
     * Shows a loading dialog and toast messages for errors.
     */
    public void updateInstances() {
        new UpdateInstancesTask().execute();
    }

    /**
     * Applies a cryptographically verified remote payload to the given Config atomically.
     */
    public static InstancesVerifier.VerifiedInstancesPayload verifyAndApply(
            byte[] jsonBytes,
            String signatureBase64,
            PublicKey publicKey,
            Config targetConfig) throws InstancesVerifier.VerificationException {
        InstancesVerifier.VerifiedInstancesPayload verified = InstancesVerifier.parseAndVerifyPayload(
                jsonBytes,
                signatureBase64,
                publicKey,
                targetConfig.getInstancesVersion());

        applyPayload(verified, targetConfig);
        return verified;
    }

    /**
     * Applies an already validated payload to the given Config atomically.
     * The applied version never moves backwards, so a feed without a version field cannot
     * downgrade the rollback protection already in place.
     */
    public static void applyPayload(InstancesVerifier.VerifiedInstancesPayload verified, Config targetConfig) {
        targetConfig.setInvidiousInstances(verified.invidious);
        targetConfig.setYt2009Instances(verified.yt2009);
        targetConfig.setPipedInstances(verified.piped);
        targetConfig.setTypeTypeInstances(verified.typetype);
        targetConfig.setYtApiLegacyInstances(verified.ytapilegacy);
        targetConfig.setInstancesVersion(Math.max(targetConfig.getInstancesVersion(), verified.version));
        targetConfig.setLastUpdate(System.currentTimeMillis());
    }

    /**
     * Callback interface for when instances have been updated.
     */
    public interface OnInstancesUpdatedListener {
        void onInstancesUpdated();

        default void onInstancesUpdateFailed(Exception error) {}
    }

    private class UpdateInstancesTask extends LegacyTask<Void, Void, Boolean> {
        private Loading load;
        private Exception error;

        @Override
        protected void onPreExecute() {
            load = new Loading(context, R.string.updating_instances);
        }

        @Override
        protected Boolean doInBackground(Void... params) {
            Exception primaryError = null;
            try {
                applyFromFeed(config.getInstancesUpdateUrl(), true);
                persistAppliedInstances();
                return true;
            } catch (Exception e) {
                primaryError = e;
            }

            // The configured feed failed. Fall back to the upstream community feed, which is the list
            // notPipe ships and refreshes; it publishes no detached signature, so it is applied after
            // URL/schema validation only.
            try {
                applyFromFeed(Config.FALLBACK_INSTANCES_UPDATE_URL, false);
                persistAppliedInstances();
                return true;
            } catch (Exception e) {
                error = primaryError != null ? primaryError : e;
                return false;
            }
        }

        private void persistAppliedInstances() {
            ConfigManager.getInstance().saveConfig(config);
            Manager.getInstance().reloadInstances();
        }

        /**
         * Fetches one instance feed and applies it to the working config.
         * A feed that publishes a detached .sig is verified before anything is parsed or applied.
         * A feed that publishes no .sig is validated (URLs, scheme, host, version) and then applied.
         */
        private void applyFromFeed(String rawUrl, boolean requireHttps) throws Exception {
            String jsonUrl = InstancesVerifier.validateFeedUrl(rawUrl, requireHttps);
            byte[] jsonBytes = HttpClient.executeToBytes(new HttpRequest(jsonUrl));

            String sigText = null;
            try {
                byte[] sigBytes = HttpClient.executeToBytes(
                        new HttpRequest(InstancesVerifier.buildSignatureUrl(jsonUrl, requireHttps)));
                sigText = new String(sigBytes, StandardCharsets.UTF_8).trim();
            } catch (Exception noSignaturePublished) {
                sigText = null;
            }

            if (sigText != null && sigText.length() > 0) {
                PublicKey publicKey = InstancesVerifier.decodeDefaultPublicKey();
                verifyAndApply(jsonBytes, sigText, publicKey, config);
            } else {
                InstancesVerifier.VerifiedInstancesPayload payload =
                        InstancesVerifier.parseUnsignedFeed(jsonBytes, config.getInstancesVersion());
                applyPayload(payload, config);
            }
        }

        @Override
        protected void onPostExecute(Boolean success) {
            if (load != null) {
                load.dismiss();
            }
            if (Boolean.TRUE.equals(success)) {
                if (listener != null) {
                    listener.onInstancesUpdated();
                }
                return;
            }
            String errMsg = (error != null && error.getMessage() != null && error.getMessage().length() > 0)
                    ? error.getMessage()
                    : "Verification failed";
            Toast.makeText(context, context.getString(R.string.update_failed, errMsg), Toast.LENGTH_LONG).show();
            if (listener != null) {
                listener.onInstancesUpdateFailed(error);
            }
        }
    }
}
