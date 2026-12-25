/*
 * ORCA — Android Video Client
 * Copyright © 2026 Malek Hassan Ashour. Licensed under GPL-3.0-only.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package io.github.gohoski.orca.player;

import androidx.media3.common.PlaybackException;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.HttpDataSource;

import java.util.Locale;

import io.github.gohoski.orca.R;

/**
 * Maps Media3 {@link PlaybackException} failures into structured, user-facing ORCA categories.
 * Avoids blind retries and never exposes raw tokens or sensitive URLs.
 */
public final class PlaybackErrorMapper {
    public enum Category {
        NETWORK,
        EXPIRED_OR_FORBIDDEN,
        NOT_FOUND,
        UNSUPPORTED_FORMAT,
        AUDIO_ERROR,
        SERVER_ERROR,
        UNKNOWN
    }

    public static final class MappedError {
        public final Category category;
        public final int messageResId;
        public final int httpStatusCode;
        public final int errorCode;
        public final boolean shouldRefreshSource;
        public final boolean recoverable;

        public MappedError(
                Category category,
                int messageResId,
                int httpStatusCode,
                boolean shouldRefreshSource,
                boolean recoverable) {
            this(category, messageResId, httpStatusCode, 0, shouldRefreshSource, recoverable);
        }

        public MappedError(
                Category category,
                int messageResId,
                int httpStatusCode,
                int errorCode,
                boolean shouldRefreshSource,
                boolean recoverable) {
            this.category = category;
            this.messageResId = messageResId;
            this.httpStatusCode = httpStatusCode;
            this.errorCode = errorCode;
            this.shouldRefreshSource = shouldRefreshSource;
            this.recoverable = recoverable;
        }
    }

    private PlaybackErrorMapper() {
    }

    @UnstableApi
    public static MappedError fromException(PlaybackException error) {
        if (error == null) {
            return classify(PlaybackException.ERROR_CODE_UNSPECIFIED, 0, "");
        }
        int httpStatus = extractHttpStatusCode(error);
        String msg = error.getMessage() != null ? error.getMessage() : "";
        return classify(error.errorCode, httpStatus, msg);
    }

    @UnstableApi
    private static int extractHttpStatusCode(Throwable error) {
        Throwable cursor = error;
        int depth = 0;
        while (cursor != null && depth < 8) {
            if (cursor instanceof HttpDataSource.InvalidResponseCodeException) {
                return ((HttpDataSource.InvalidResponseCodeException) cursor).responseCode;
            }
            cursor = cursor.getCause();
            depth++;
        }
        return 0;
    }

    /**
     * Returns true when a manifest or container parsing error may succeed by retrying
     * without an explicit MediaItem MIME type so ExoPlayer can auto-sniff the stream.
     */
    public static boolean shouldRetryWithoutMime(int errorCode) {
        return errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED
                || errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED
                || errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED
                || errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED;
    }

    /**
     * Returns true when a failure came from codec/decoder initialization or runtime decoding,
     * which can often recover on Samsung / Android 16 devices with synchronous queueing.
     */
    public static boolean isCodecOrDecoderError(int errorCode) {
        return errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED
                || errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED
                || errorCode == PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED;
    }

    /**
     * Pure classification method suitable for unit testing without Android framework dependencies.
     */
    public static MappedError classify(int errorCode, int httpStatusCode, String message) {
        String lower = message != null ? message.toLowerCase(Locale.US) : "";

        if (httpStatusCode == 401 || httpStatusCode == 403 || httpStatusCode == 410) {
            return new MappedError(
                    Category.EXPIRED_OR_FORBIDDEN,
                    R.string.player_err_expired,
                    httpStatusCode,
                    errorCode,
                    true,
                    true);
        }
        if (httpStatusCode == 404) {
            return new MappedError(
                    Category.NOT_FOUND,
                    R.string.player_err_not_found,
                    httpStatusCode,
                    errorCode,
                    true,
                    true);
        }
        if (httpStatusCode >= 500 && httpStatusCode < 600) {
            return new MappedError(
                    Category.SERVER_ERROR,
                    R.string.player_err_server,
                    httpStatusCode,
                    errorCode,
                    true,
                    true);
        }

        if (errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND) {
            return new MappedError(
                    Category.NOT_FOUND,
                    R.string.player_err_not_found,
                    httpStatusCode,
                    errorCode,
                    false,
                    false);
        }

        if (errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED
                || errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED
                || errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_INIT_FAILED
                || errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_WRITE_FAILED) {
            return new MappedError(
                    Category.AUDIO_ERROR,
                    R.string.player_err_audio,
                    httpStatusCode,
                    errorCode,
                    false,
                    true);
        }

        if (errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED
                || errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED
                || errorCode == PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED) {
            return new MappedError(
                    Category.UNSUPPORTED_FORMAT,
                    R.string.unsupported_format,
                    httpStatusCode,
                    errorCode,
                    true,
                    true);
        }

        if (errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED
                || errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED
                || errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED
                || errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED
                || errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED
                || errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES) {
            return new MappedError(
                    Category.UNSUPPORTED_FORMAT,
                    R.string.unsupported_format,
                    httpStatusCode,
                    errorCode,
                    false,
                    false);
        }

        if (errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
                || errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
                || errorCode == PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED
                || errorCode == PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE
                || errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED
                || lower.contains("timeout")
                || lower.contains("network")
                || lower.contains("unable to connect")) {
            return new MappedError(
                    Category.NETWORK,
                    R.string.player_err_network,
                    httpStatusCode,
                    errorCode,
                    true,
                    true);
        }

        if (errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS) {
            return new MappedError(
                    Category.EXPIRED_OR_FORBIDDEN,
                    R.string.player_err_expired,
                    httpStatusCode,
                    errorCode,
                    true,
                    true);
        }

        return new MappedError(
                Category.UNKNOWN,
                R.string.player_err_generic,
                httpStatusCode,
                errorCode,
                false,
                true);
    }
}
