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

        targetConfig.setInvidiousInstances(verified.invidious);
        targetConfig.setYt2009Instances(verified.yt2009);
        targetConfig.setPipedInstances(verified.piped);
        targetConfig.setTypeTypeInstances(verified.typetype);
        targetConfig.setYtApiLegacyInstances(verified.ytapilegacy);
        targetConfig.setInstancesVersion(verified.version);
        targetConfig.setLastUpdate(System.currentTimeMillis());
        return verified;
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
            try {
                String jsonUrl = InstancesVerifier.validateUpdaterUrl(config.getInstancesUpdateUrl());
                String sigUrl = InstancesVerifier.buildSignatureUrl(jsonUrl);

                byte[] jsonBytes = HttpClient.executeToBytes(new HttpRequest(jsonUrl));
                byte[] sigBytes = HttpClient.executeToBytes(new HttpRequest(sigUrl));
                String sigText = new String(sigBytes, StandardCharsets.UTF_8).trim();

                PublicKey publicKey = InstancesVerifier.decodeDefaultPublicKey();
                verifyAndApply(jsonBytes, sigText, publicKey, config);

                ConfigManager.getInstance().saveConfig(config);
                Manager.getInstance().reloadInstances();
                return true;
            } catch (Exception e) {
                error = e;
                return false;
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
