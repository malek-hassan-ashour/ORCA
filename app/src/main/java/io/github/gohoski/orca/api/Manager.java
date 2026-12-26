package io.github.gohoski.orca.api;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import io.github.gohoski.orca.OrcaApp;
import io.github.gohoski.orca.R;
import io.github.gohoski.orca.config.Config;
import io.github.gohoski.orca.config.ConfigManager;
import io.github.gohoski.orca.data.ShortVideoItem;
import io.github.gohoski.orca.data.VideoInfo;
import io.github.gohoski.orca.discovery.ShortsDetector;
import io.github.gohoski.orca.http.HttpClient;
import io.github.gohoski.orca.http.VideoTooLongException;

/**
 * Manager class for handling multiple API instances with fallback capability.
 */
public class Manager {
    private static Manager instance;
    private Random random;
    private ConfigManager configManager;

    private List<Metadata> metadataInstances;
    private List<VideoStream> videoInstances; //360p only
    private List<VideoStream> hqInstances; //high-quality instances (480p+)
    private List<Conversion> conversionInstances; // Tracks instances capable of conversion
    private List<ChannelApi> channelApiInstances; // Tracks instances capable of ChannelApi
    private List<RegionalMetadata> regionalInstances; // Invidious & Piped only
    private Metadata metadataProxy;

    private Manager() {
        random = new Random();
    }

    static Manager createForTest(
            List<Metadata> metadataInstances,
            List<VideoStream> videoInstances,
            List<VideoStream> hqInstances,
            List<Conversion> conversionInstances,
            List<ChannelApi> channelApiInstances,
            List<RegionalMetadata> regionalInstances,
            Random random) {
        Manager m = new Manager();
        m.random = random != null ? random : new Random(0L);
        m.metadataInstances = metadataInstances != null ? new CopyOnWriteArrayList<Metadata>(metadataInstances) : new CopyOnWriteArrayList<Metadata>();
        m.videoInstances = videoInstances != null ? new CopyOnWriteArrayList<VideoStream>(videoInstances) : new CopyOnWriteArrayList<VideoStream>();
        m.hqInstances = hqInstances != null ? new CopyOnWriteArrayList<VideoStream>(hqInstances) : new CopyOnWriteArrayList<VideoStream>();
        m.conversionInstances = conversionInstances != null ? new CopyOnWriteArrayList<Conversion>(conversionInstances) : new CopyOnWriteArrayList<Conversion>();
        m.channelApiInstances = channelApiInstances != null ? new CopyOnWriteArrayList<ChannelApi>(channelApiInstances) : new CopyOnWriteArrayList<ChannelApi>();
        m.regionalInstances = regionalInstances != null ? new CopyOnWriteArrayList<RegionalMetadata>(regionalInstances) : new CopyOnWriteArrayList<RegionalMetadata>();
        return m;
    }

    public static synchronized void init() {
        if (instance == null) {
            instance = new Manager();
            instance.initializeInstances();
        }
    }

    public static Manager getInstance() {
        if (instance == null) {
            throw new IllegalStateException("Manager.init() must be called first!");
        }
        return instance;
    }

    private synchronized void initializeInstances() {
        metadataProxy = null;

        if (metadataInstances == null) {
            metadataInstances = new CopyOnWriteArrayList<Metadata>();
            videoInstances = new CopyOnWriteArrayList<VideoStream>();
            hqInstances = new CopyOnWriteArrayList<VideoStream>();
            conversionInstances = new CopyOnWriteArrayList<Conversion>();
            channelApiInstances = new CopyOnWriteArrayList<ChannelApi>();
            regionalInstances = new CopyOnWriteArrayList<RegionalMetadata>();
        } else {
            metadataInstances.clear();
            videoInstances.clear();
            hqInstances.clear();
            conversionInstances.clear();
            channelApiInstances.clear();
            regionalInstances.clear();
        }

        if (configManager == null) {
            try {
                configManager = ConfigManager.getInstance();
            } catch (IllegalStateException ignored) {
                return;
            }
        }

        Config config = configManager.getConfig();

        List<String> invInstances = config.getInvidiousInstances();
        for (int i = 0; i < invInstances.size(); i++) {
            Invidious inv = new Invidious(invInstances.get(i));
            metadataInstances.add(inv);
            videoInstances.add(inv);
            regionalInstances.add(inv);
        }

        List<String> yt2009List = config.getYt2009Instances();
        for (int i = 0; i < yt2009List.size(); i++) {
            Yt2009 yt2009 = new Yt2009(yt2009List.get(i));
            videoInstances.add(yt2009);
            hqInstances.add(yt2009);
            conversionInstances.add(yt2009);
            channelApiInstances.add(yt2009);
        }

        List<String> pipedList = config.getPipedInstances();
        for (int i = 0; i < pipedList.size(); i++) {
            String[] parts = pipedList.get(i).split(",", 2);
            String baseUrl = parts[0];
            String proxyUrl = parts.length > 1 ? parts[1] : parts[0];
            Piped piped = new Piped(baseUrl, proxyUrl);
            metadataInstances.add(piped);
            videoInstances.add(piped);
            regionalInstances.add(piped);
        }

        List<String> typeTypeList = config.getTypeTypeInstances();
        for (int i = 0; i < typeTypeList.size(); i++) {
            TypeType typeType = new TypeType(typeTypeList.get(i));
            metadataInstances.add(typeType);
            videoInstances.add(typeType);
            hqInstances.add(typeType);
            channelApiInstances.add(typeType);
        }

        List<String> ytApiInstances = config.getYtApiLegacyInstances();
        for (int i = 0; i < ytApiInstances.size(); i++) {
            YtApiLegacy ytApi = new YtApiLegacy(ytApiInstances.get(i));
            metadataInstances.add(ytApi);
            videoInstances.add(ytApi);
            hqInstances.add(ytApi);
            conversionInstances.add(ytApi);
        }
    }

    public Metadata getMetadata() {
        if (metadataInstances.isEmpty()) throw new IllegalStateException("No Metadata instances");
        if (metadataProxy == null) {
            metadataProxy = createStatefulFallbackProxy(Metadata.class, metadataInstances);
        }
        return metadataProxy;
    }

    /**
     * Retrieves a single raw Metadata instance without a dynamic fallback proxy wrapper.
     * Useful for optional fallback operations (like channel icons).
     */
    public Metadata getRandomMetadata() {
        if (metadataInstances == null) {
            return null;
        }
        List<Metadata> pool = new ArrayList<Metadata>(metadataInstances);
        if (pool.isEmpty()) {
            return null;
        }
        return pool.get(random.nextInt(pool.size()));
    }

    /**
     * Retrieves a random Metadata instance, preferring one other than {@code exclude}.
     * Used to retry an optional fallback operation (like channel icons) on a different instance.
     * The given instance is used only when no alternative is available.
     *
     * @param exclude the instance to avoid, may be null
     * @return a random Metadata instance, or null if none are configured
     */
    public Metadata getRandomMetadata(Metadata exclude) {
        if (metadataInstances == null || metadataInstances.isEmpty()) {
            return null;
        }
        List<Metadata> pool = new ArrayList<Metadata>(metadataInstances);
        if (exclude != null && pool.size() > 1) {
            pool.remove(exclude);
        }
        return pool.get(random.nextInt(pool.size()));
    }

    /**
     * Retrieves a Metadata proxy prioritizing YtApiLegacy instances.
     * Returns null if no YtApiLegacy instances are configured.
     */
    public Metadata getPopularMetadata() {
        if (metadataInstances == null || metadataInstances.isEmpty()) {
            return null;
        }

        List<Metadata> ytApiList = new ArrayList<Metadata>();
        for (int i = 0; i < metadataInstances.size(); i++) {
            Metadata m = metadataInstances.get(i);
            if (m instanceof YtApiLegacy) {
                ytApiList.add(m);
            }
        }

        if (ytApiList.isEmpty()) {
            return null;
        }

        return createStatefulFallbackProxy(Metadata.class, ytApiList);
    }

    public boolean hasRegionalInstances() {
        return regionalInstances != null && !regionalInstances.isEmpty();
    }

    /**
     * Fetches regional trending from Invidious or Piped instances with failover.
     * Returns empty list if no regional instances are configured or all fail.
     */
    public List<VideoInfo> fetchRegionalTrending(String regionCode, String category, String[] usedSourceOut) {
        if (regionalInstances == null || regionalInstances.isEmpty()) {
            return new ArrayList<VideoInfo>();
        }
        List<RegionalMetadata> pool = new ArrayList<RegionalMetadata>(regionalInstances);
        java.util.Collections.shuffle(pool, random);
        for (int i = 0; i < pool.size(); i++) {
            RegionalMetadata instance = pool.get(i);
            try {
                List<VideoInfo> list = instance.getRegionalTrending(regionCode, category);
                if (list != null && !list.isEmpty()) {
                    if (usedSourceOut != null && usedSourceOut.length > 0) {
                        usedSourceOut[0] = instance.getName() + ":" + instance.getHost();
                    }
                    return list;
                }
            } catch (Exception e) {
                if (isDeadInstanceError(e)) {
                    removeDeadInstance(instance);
                }
            }
        }
        return new ArrayList<VideoInfo>();
    }

    /**
     * Executes a search with backend sorting on RegionalMetadata instances,
     * falling back to standard Metadata search with in-memory sort if needed.
     */
    public List<VideoInfo> searchWithSort(String query, String sortBy, String regionCode) throws IOException {
        if (regionalInstances != null && !regionalInstances.isEmpty()) {
            List<RegionalMetadata> pool = new ArrayList<RegionalMetadata>(regionalInstances);
            java.util.Collections.shuffle(pool, random);
            for (int i = 0; i < pool.size(); i++) {
                RegionalMetadata instance = pool.get(i);
                try {
                    List<VideoInfo> list = instance.searchSorted(query, sortBy, regionCode);
                    if (list != null && !list.isEmpty()) {
                        return list;
                    }
                } catch (Exception e) {
                    if (isDeadInstanceError(e)) {
                        removeDeadInstance(instance);
                    }
                }
            }
        }
        List<VideoInfo> fallback = getMetadata().search(query);
        if (RegionalMetadata.SORT_NEWEST.equals(sortBy)) {
            java.util.Collections.sort(fallback, new java.util.Comparator<VideoInfo>() {
                @Override
                public int compare(VideoInfo a, VideoInfo b) {
                    long ta = a.publishedAt != null ? a.publishedAt.getTime() : 0L;
                    long tb = b.publishedAt != null ? b.publishedAt.getTime() : 0L;
                    return Long.compare(tb, ta);
                }
            });
        } else if (RegionalMetadata.SORT_MOST_VIEWED.equals(sortBy)) {
            java.util.Collections.sort(fallback, new java.util.Comparator<VideoInfo>() {
                @Override
                public int compare(VideoInfo a, VideoInfo b) {
                    return Long.compare(b.views, a.views);
                }
            });
        }
        return fallback;
    }

    /**
     * Fetches a specific page of sorted regional discovery results for continuous scrolling.
     * Falls back cleanly to an empty list when the active provider does not support pagination.
     */
    public List<VideoInfo> searchWithSortPage(String query, String sortBy, String regionCode, int page) throws IOException {
        if (page <= 1) {
            return searchWithSort(query, sortBy, regionCode);
        }
        if (regionalInstances != null && !regionalInstances.isEmpty()) {
            List<RegionalMetadata> pool = new ArrayList<RegionalMetadata>(regionalInstances);
            java.util.Collections.shuffle(pool, random);
            for (int i = 0; i < pool.size(); i++) {
                RegionalMetadata instance = pool.get(i);
                try {
                    List<VideoInfo> result = instance.searchSortedPage(query, sortBy, regionCode, page);
                    if (result != null && !result.isEmpty()) {
                        return result;
                    }
                } catch (Exception e) {
                    if (isDeadInstanceError(e)) {
                        removeDeadInstance(instance);
                    }
                }
            }
        }
        return new ArrayList<VideoInfo>();
    }

    /**
     * Fetches verified ShortVideoItem candidates via Invidious/Piped first, then
     * falls back to YtApiLegacy/general #shorts search with strict duration verification.
     */
    public List<ShortVideoItem> fetchShortsCandidates(String regionCode, int page) throws IOException {
        List<ShortVideoItem> combined = new ArrayList<ShortVideoItem>();
        Throwable lastError = null;
        if (regionalInstances != null && !regionalInstances.isEmpty()) {
            List<RegionalMetadata> pool = new ArrayList<RegionalMetadata>(regionalInstances);
            java.util.Collections.shuffle(pool, random);
            for (int i = 0; i < pool.size(); i++) {
                RegionalMetadata instance = pool.get(i);
                try {
                    List<ShortVideoItem> list = instance.getShortsCandidates(regionCode, page);
                    if (list != null && !list.isEmpty()) {
                        combined.addAll(list);
                        break;
                    }
                } catch (Exception e) {
                    lastError = e;
                    if (isDeadInstanceError(e)) {
                        removeDeadInstance(instance);
                    }
                }
            }
        }

        if (combined.isEmpty() && metadataInstances != null) {
            for (int i = 0; i < metadataInstances.size(); i++) {
                Metadata m = metadataInstances.get(i);
                if (m instanceof YtApiLegacy) {
                    try {
                        List<ShortVideoItem> legacy = ((YtApiLegacy) m).searchShortsFallback(page);
                        if (legacy != null && !legacy.isEmpty()) {
                            combined.addAll(legacy);
                            break;
                        }
                    } catch (Exception e) {
                        lastError = e;
                        if (isDeadInstanceError(e)) {
                            removeDeadInstance(m);
                        }
                    }
                }
            }
        }

        if (combined.isEmpty() && metadataInstances != null && !metadataInstances.isEmpty()) {
            String[] queries = page > 1
                    ? new String[] { "#youtubeshorts", "trending shorts" }
                    : new String[] { "#shorts", "#youtubeshorts" };
            for (int qIdx = 0; qIdx < queries.length && combined.isEmpty(); qIdx++) {
                try {
                    List<VideoInfo> fallbackSearch = getMetadata().search(queries[qIdx]);
                    if (fallbackSearch != null) {
                        for (int i = 0; i < fallbackSearch.size(); i++) {
                            ShortVideoItem verified = ShortsDetector.verifyCandidate(
                                    fallbackSearch.get(i), false, "", true, "GLOBAL", "Metadata");
                            if (verified != null) {
                                combined.add(verified);
                            }
                        }
                    }
                } catch (Exception e) {
                    lastError = e;
                }
            }
        }

        List<ShortVideoItem> result = ShortsDetector.deduplicate(combined);
        if (result.isEmpty() && lastError != null) {
            if (lastError instanceof IOException) {
                throw (IOException) lastError;
            }
            throw new IOException(lastError.getMessage(), lastError);
        }
        return result;
    }

    public VideoStream getVideoStream() {
        if (videoInstances.isEmpty()) throw new IllegalStateException("No VideoStream instances");
        return createStatefulFallbackProxy(VideoStream.class, videoInstances);
    }

    public ChannelApi getChannelApi() {
        if (channelApiInstances.isEmpty()) throw new IllegalStateException("No ChannelApi instances");
        return createStatefulFallbackProxy(ChannelApi.class, channelApiInstances);
    }

    public List<Conversion> getConversion() {
        return conversionInstances;
    }

    /**
     * Notified each time a failover loop starts a fetch attempt against another instance.
     */
    public interface InstanceAttemptListener {
        void onInstanceAttempt(VideoStream instance);
    }

    public String getVideoUrl(String videoId, String quality, int timeout, VideoStream[] successfulInstance) throws IOException {
        return getVideoUrl(videoId, quality, timeout, successfulInstance, null);
    }

    public String getVideoUrl(String videoId, String quality, int timeout, VideoStream[] successfulInstance, InstanceAttemptListener attemptListener) throws IOException {
        return getVideoUrl(videoId, quality, timeout, successfulInstance, attemptListener, null);
    }

    public String getVideoUrl(String videoId, String quality, int timeout, VideoStream[] successfulInstance, InstanceAttemptListener attemptListener, Set<String> excludedHosts) throws IOException {
        String normalizedQuality = (quality != null && quality.trim().length() > 0) ? quality.trim() : "360";
        boolean is360 = "360".equals(normalizedQuality);
        List<VideoStream> primaryPool = is360
                ? new ArrayList<VideoStream>(videoInstances)
                : new ArrayList<VideoStream>(hqInstances);
        List<VideoStream> fallbackPool = is360
                ? new ArrayList<VideoStream>()
                : new ArrayList<VideoStream>(videoInstances);

        if (primaryPool.isEmpty() && fallbackPool.isEmpty()) {
            reloadInstances();
            throw new IOException("No video instances left");
        }

        java.util.Collections.shuffle(primaryPool, random);
        java.util.Collections.shuffle(fallbackPool, random);

        Set<String> attemptedHosts = new HashSet<String>();
        if (excludedHosts != null && !excludedHosts.isEmpty()) {
            attemptedHosts.addAll(excludedHosts);
        }
        Throwable lastError = null;

        // Try the requested quality pool first (preserving HQ routing when available)
        for (int i = 0; i < primaryPool.size(); i++) {
            VideoStream currentInstance = primaryPool.get(i);
            String host = safeHost(currentInstance);
            if (host != null && attemptedHosts.contains(host)) {
                continue;
            }
            if (host != null) attemptedHosts.add(host);
            if (attemptListener != null) attemptListener.onInstanceAttempt(currentInstance);
            try {
                String url = currentInstance.getVideoUrl(videoId, normalizedQuality, timeout);
                if (successfulInstance != null && successfulInstance.length > 0) {
                    successfulInstance[0] = currentInstance;
                }
                return url;
            } catch (ContentUnavailableException e) {
                e.printStackTrace();
                throw e;
            } catch (FileNotFoundException e) {
                throw e;
            } catch (Exception e) {
                if (isDeadInstanceError(e)) {
                    removeDeadInstance(currentInstance);
                }
                lastError = e;
            }
        }

        // Fall back to standard videoInstances (Invidious/Piped) when HQ pool is empty or fails
        for (int i = 0; i < fallbackPool.size(); i++) {
            VideoStream currentInstance = fallbackPool.get(i);
            String host = safeHost(currentInstance);
            if (host != null && attemptedHosts.contains(host)) {
                continue;
            }
            if (host != null) attemptedHosts.add(host);
            if (attemptListener != null) attemptListener.onInstanceAttempt(currentInstance);
            try {
                String url = currentInstance.getVideoUrl(videoId, "360", timeout);
                if (successfulInstance != null && successfulInstance.length > 0) {
                    successfulInstance[0] = currentInstance;
                }
                return url;
            } catch (ContentUnavailableException e) {
                e.printStackTrace();
                throw e;
            } catch (FileNotFoundException e) {
                throw e;
            } catch (Exception e) {
                if (isDeadInstanceError(e)) {
                    removeDeadInstance(currentInstance);
                }
                lastError = e;
            }
        }

        if (lastError != null) {
            if (videoInstances.isEmpty() && hqInstances.isEmpty()) {
                reloadInstances();
                showConnectionErrorToast();
            }
            if (lastError instanceof IOException) throw (IOException) lastError;
            throw new IOException(lastError.getMessage());
        }
        throw new IOException("All instances failed");
    }

    private static String safeHost(VideoStream stream) {
        if (stream == null) return null;
        try {
            return stream.getHost();
        } catch (Exception ignored) {
            return null;
        }
    }

    public String getConvUrl(String videoId, String quality, Codec codec, VideoStream[] successfulInstance) throws IOException {
        return getConvUrl(videoId, quality, codec, successfulInstance, null);
    }

    public String getConvUrl(String videoId, String quality, Codec codec, VideoStream[] successfulInstance, InstanceAttemptListener attemptListener) throws IOException {
        if (configManager.getConfig().isConvertVideos()) {
            if (conversionInstances.isEmpty()) {
                reloadInstances();
                throw new IOException("No conversion instances left");
            }

            List<Conversion> targetConvList = new ArrayList<Conversion>(conversionInstances);

            java.util.Collections.shuffle(targetConvList, random);

            for (int i = 0; i < targetConvList.size(); i++) {
                Conversion currentInstance = targetConvList.get(i);
                if (attemptListener != null && currentInstance instanceof VideoStream) {
                    attemptListener.onInstanceAttempt((VideoStream) currentInstance);
                }
                try {
                    String url = currentInstance.getConvUrl(videoId, codec);
                    if (successfulInstance != null && successfulInstance.length > 0 && currentInstance instanceof VideoStream) {
                        successfulInstance[0] = (VideoStream) currentInstance;
                    }
                    return url;
                } catch (Exception e) {
                    if (e instanceof ContentUnavailableException) {
                        throw (ContentUnavailableException) e;
                    } if (e instanceof VideoTooLongException) {
                        throw (VideoTooLongException) e;
                    } conversionInstances.remove(currentInstance);
                    if (isDeadInstanceError(e)) {
                        removeDeadInstance(currentInstance);
                    }
                }
            }
        }

        // Fall back to standard stream URLs if conversion is disabled or if all conversion attempts fail
        return getVideoUrl(videoId, quality, HttpClient.CONVERSION_TIMEOUT, successfulInstance, attemptListener);
    }

    /**
     Creates a dynamic proxy that retains one instance for the lifespan of the Activity.
     */
    @SuppressWarnings("unchecked")
    private <T> T createStatefulFallbackProxy(final Class<T> interfaceClass, final List<T> pool) {
        return (T) Proxy.newProxyInstance(
                interfaceClass.getClassLoader(),
                new Class<?>[]{ interfaceClass },
                new StatefulFallbackHandler<T>(interfaceClass, pool)
        );
    }

    /**
     * Invocation handler backing the stateful fallback proxies, retaining one instance per proxy.
     */
    private class StatefulFallbackHandler<T> implements InvocationHandler {
        private final Class<T> interfaceClass;
        private final List<T> pool;
        private T currentInstance = null;

        StatefulFallbackHandler(Class<T> interfaceClass, List<T> pool) {
            this.interfaceClass = interfaceClass;
            this.pool = pool;
        }

        Object getCurrentInstance() {
            return currentInstance;
        }

        private void pickNewInstance() {
            List<T> snapshot = new ArrayList<T>(pool);
            if (!snapshot.isEmpty()) {
                currentInstance = snapshot.get(random.nextInt(snapshot.size()));
            } else {
                currentInstance = null;
            }
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            if (currentInstance == null) pickNewInstance();

            Throwable lastError = null;
            List<T> localPool = new ArrayList<T>(pool);

            while (!localPool.isEmpty()) {
                if (currentInstance == null || !localPool.contains(currentInstance)) {
                    currentInstance = localPool.get(random.nextInt(localPool.size()));
                }

                try {
                    return method.invoke(currentInstance, args);
                } catch (InvocationTargetException e) {
                    Throwable cause = e.getCause();
                    if (cause instanceof ContentUnavailableException || cause instanceof OutOfMemoryError) {
                        throw cause;
                    }
                    e.printStackTrace();
                    lastError = e.getCause();
                    localPool.remove(currentInstance);

                    if (isDeadInstanceError(lastError)) {
                        removeDeadInstance(currentInstance);
                    }
                    currentInstance = null;
                }
            }

            if (pool.isEmpty()) {
                reloadInstances();
                showConnectionErrorToast();
            }

            if (lastError != null) throw lastError;
            throw new IOException("No available instances left for " + interfaceClass.getSimpleName());
        }
    }

    /**
     * Returns the raw instance currently retained by a stateful fallback proxy,
     * or null when the given object is not such a proxy or hasn't served a request yet.
     */
    public Object getCurrentInstance(Object proxy) {
        if (proxy == null || !Proxy.isProxyClass(proxy.getClass())) return null;
        InvocationHandler handler = Proxy.getInvocationHandler(proxy);
        if (handler instanceof StatefulFallbackHandler) {
            return ((StatefulFallbackHandler) handler).getCurrentInstance();
        }
        return null;
    }

    /**
     * Resolves the VideoStream capability of the instance currently backing the given
     * Metadata fallback proxy, or null when it cannot serve video streams.
     */
    public VideoStream resolveVideoStream(Metadata metadata) {
        Object current = getCurrentInstance(metadata);
        return current instanceof VideoStream ? (VideoStream) current : null;
    }

    public void removeDeadInstance(Object instance) {
        final String host;
        try {
            host = (String) instance.getClass().getMethod("getHost").invoke(instance);
            notifyDeadInstance(host);
        } catch (Exception ignored) { return; }
        removeByHost(metadataInstances, host);
        removeByHost(videoInstances, host);
        removeByHost(hqInstances, host);
        removeByHost(conversionInstances, host);
        removeByHost(channelApiInstances, host);
        removeByHost(regionalInstances, host);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void removeByHost(List list, String host) {
        if (list == null || host == null) return;
        List toRemove = new ArrayList();
        for (Object item : list) {
            try {
                String itemHost = (String) item.getClass().getMethod("getHost").invoke(item);
                if (host.equals(itemHost)) {
                    toRemove.add(item);
                }
            } catch (Exception ignored) {}
        }
        if (!toRemove.isEmpty()) {
            list.removeAll(toRemove);
        }
    }

    private void notifyDeadInstance(final String name) {
        final Context context = OrcaApp.getAppContext();
        if (context == null) return;
        try {
            new Handler(Looper.getMainLooper()).post(new Runnable() {
                @Override
                public void run() {
                    try {
                        Toast.makeText(context,
                                context.getString(R.string.dead_instance, name),
                                Toast.LENGTH_SHORT).show();
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                }
            });
        } catch (Throwable ignored) {}
    }

    private void showConnectionErrorToast() {
        final Context context = OrcaApp.getAppContext();
        if (context == null) return;
        try {
            new Handler(Looper.getMainLooper()).post(new Runnable() {
                @Override
                public void run() {
                    try {
                        Toast.makeText(context,
                                "check your internet connection",
                                Toast.LENGTH_SHORT).show();
                    } catch (Exception ignored) {}
                }
            });
        } catch (Throwable ignored) {}
    }

    private boolean isDeadInstanceError(Throwable t) {
        if (t == null) return false;

        if (!io.github.gohoski.orca.Utils.hasConnection(OrcaApp.getAppContext())) {
            return false;
        }

        if (t instanceof SocketTimeoutException ||
                t instanceof ConnectException ||
                t instanceof UnknownHostException) {
            return true;
        }

        return false;
    }

    public void reloadInstances() {
        initializeInstances();
    }

    public List<VideoStream> getVideoInstances() {
        return videoInstances;
    }

    public List<VideoStream> getHqInstances() {
        return hqInstances;
    }

    public static class InstanceInfo {
        public VideoStream instance;
        public String host;
        public String name;
        public boolean supportsAllQualities;
    }

    public List<InstanceInfo> videoInstancesInfo() {
        initializeInstances();
        List<InstanceInfo> result = new ArrayList<InstanceInfo>();
        List<VideoStream> allKnown = new ArrayList<VideoStream>();
        List<String> processed = new ArrayList<String>();
        allKnown.addAll(videoInstances);
        allKnown.addAll(hqInstances);

        for (int i = 0; i < allKnown.size(); i++) {
            VideoStream instance = allKnown.get(i);
            InstanceInfo info = new InstanceInfo();
            info.instance = instance;
            info.host = instance.getHost();
            info.name = instance.getName();
            info.supportsAllQualities = !(instance instanceof Invidious) && !(instance instanceof Piped);
            if (!processed.contains(info.host)) {
                result.add(info);
                processed.add(info.host);
            }
        }

        return result;
    }
}