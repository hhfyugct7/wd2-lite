package com.winlator.cmod.wd2;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.contents.ContentProfile;
import com.winlator.cmod.contents.ContentsManager;
import com.winlator.cmod.contents.Downloader;
import com.winlator.cmod.core.EnvVars;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.GPUInformation;
import com.winlator.cmod.core.KeyValueSet;
import com.winlator.cmod.fexcore.FEXCorePreset;
import com.winlator.cmod.xenvironment.ImageFs;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Watch Dogs 2 profile for this fork (Winulator Ludashi 5.0 base).
 *
 * The game is x86-64 Windows code. It runs inside a native ARM64 Proton 11
 * (arm64ec) prefix: FEXCore translates the guest CPU, the Proton/Wine side is
 * native ARM64. Box64 is not used anywhere.
 *
 * Three facts drive every setting here:
 *
 *  - DXVK ships as x86-64 PE (every "arm64ec" DXVK build in the ecosystem does,
 *    including the ones in the Winlator content catalogs), so Direct3D is
 *    translated by FEXCore too. What we can control is that translation's cost:
 *    a recent DXVK, async pipeline compilation so new shaders never stall a
 *    frame, and a hard frame cap.
 *  - Watch Dogs 2's Disrupt engine relies on x86 total-store-order semantics, so
 *    FEXCore must run with TSO enabled. The presets that disable TSO
 *    (PERFORMANCE / EXTREME) are fast in general but wrong for this engine, so
 *    the default keeps TSO on.
 *  - The translation work is CPU bound, so the guest is pinned to the big
 *    cores; the little cores are where frame-time spikes come from.
 */
public abstract class WD2Profile {
    private static final String TAG = "WD2Profile";

    public static final String CONTAINER_NAME = "Watch Dogs 2";
    public static final String GAME_DIR = "/storage/emulated/0/Download/Watch-Dogs-2/Watch Dogs 2";
    public static final String GAME_EXE = "bin/WatchDogs2.exe";
    public static final String SHORTCUT_NAME = "Watch Dogs 2.desktop";
    public static final String MAIN_WINE = "proton-11.0-7-arm64ec";

    /**
     * The FEXCore build that ships with the app. It carries the Windows PE
     * thunks and the matching unix side as one consistent set; the content
     * packages only replace the PE half, which would mix two releases.
     */
    public static final String FEXCORE_VERSION = "2611";

    public static final String SCREEN_SIZE = "1280x720";
    public static final String FPS_CAP = "30";

    /**
     * Video memory reported to the game. Watch Dogs 2 asks for 4 GB, so the
     * wrapper is told 4 GB; this is shared memory, it is not reserved.
     */
    public static final int VRAM_MB = 4096;

    /** FEXCore preset with FEX_TSOENABLED=1 (the Disrupt engine needs it). */
    public static final String FEXCORE_PRESET = FEXCorePreset.INTERMEDIATE;

    /** Mesa Turnip (Freedreno) ships inside the APK, so it needs no download. */
    public static final String TURNIP_DRIVER = "turnip27.0.0";
    public static final String SYSTEM_DRIVER = "System";

    /** CPU affinity choices. "auto" picks the big cores at runtime. */
    public static final String CPU_AUTO = "auto";
    public static final String CPU_ALL = "all";
    public static final String CPU_PRIME = "prime";

    /** A DXVK build the launcher can fetch and install on demand. */
    public static class DxvkBuild {
        public final String label;
        public final String url;
        public final String expectedVersion;

        DxvkBuild(String label, String url, String expectedVersion) {
            this.label = label;
            this.url = url;
            this.expectedVersion = expectedVersion;
        }
    }

    /**
     * Downloadable DXVK builds, best first.
     *
     * All of them are upstream DXVK plus Ph42oN's GPL async patch (parallel
     * pipeline compilation, so a new shader never stalls a frame). The first
     * one additionally carries doitsujin's a6xx patch, which is aimed at
     * Qualcomm/Adreno drivers. The "binsem" build adds leegao's binary
     * semaphore fallback for drivers with broken timeline semaphores.
     *
     * The version names are the ones inside each package's profile.json - the
     * names in the remote catalog are different and must not be used here.
     */
    public static final DxvkBuild[] DXVK_BUILDS = {
            new DxvkBuild("DXVK 3.2.1 · GPL async · Adreno patch",
                    "https://github.com/The412Banner/Nightlies/releases/download/dxvk-3.2.1/dxvk-gplasync-arm64ec-3.2.1-a6xx-1.wcp",
                    "v3.2.1-a6xx-gplasync-arm64ec"),
            new DxvkBuild("DXVK 3.2.1 · GPL async",
                    "https://github.com/The412Banner/Nightlies/releases/download/Dxvk-gplasync-arm64ec/dxvk-gplasync-arm64ec-3.2.1-1.wcp",
                    "v3.2.1-gplasync-arm64ec"),
            new DxvkBuild("DXVK 3.1.1 · GPL async · binary semaphores",
                    "https://github.com/The412Banner/Nightlies/releases/download/Dxvk-binsem-gplasync-arm64ec/dxvk-binsem-gplasync-arm64ec-3.1.1-1.wcp",
                    "v3.1.1-binsem-gplasync-arm64ec"),
            new DxvkBuild("DXVK 2.7.1 · GPL async (older, very stable)",
                    "https://github.com/The412Banner/Nightlies/releases/download/Dxvk-gplasync-arm64ec/dxvk-gplasync-arm64ec-2.7.1-1.wcp",
                    "2.7.1-1-gplasync-arm64ec"),
    };

    /** The DXVK bundled in the APK; used when no download is wanted or possible. */
    public static final String BUNDLED_DXVK = "2.3.1";

    /**
     * The dxwrapper config. "async"/"asyncCache" become DXVK_ASYNC and
     * DXVK_GPLASYNCCACHE, "framerate" becomes DXVK_FRAME_RATE plus a
     * dxgi.maxFrameRate cap - that cap is what keeps the frame time flat
     * instead of oscillating between 30 and 60.
     */
    public static String dxwrapperConfig(String dxvkVersion) {
        return dxwrapperConfig(dxvkVersion, FPS_CAP, VRAM_MB);
    }

    public static String dxwrapperConfig(String dxvkVersion, String fpsCap, int videoMemorySize) {
        return "version=" + dxvkVersion +
                ",framerate=" + fpsCap +
                ",async=1,asyncCache=1" +
                ",vkd3dVersion=None" +
                ",vkd3dLevel=12_1" +
                ",ddrawrapper=none" +
                ",csmt=3" +
                ",videoMemorySize=" + videoMemorySize;
    }

    /** Replaces only the DXVK version, keeping the rest of the user's tuning. */
    public static String withDxvkVersion(String config, String dxvkVersion) {
        KeyValueSet set = new KeyValueSet(config);
        set.put("version", dxvkVersion);
        return set.toString();
    }

    /**
     * Wrapper config. maxDeviceMemory caps the VRAM the Vulkan wrapper reports
     * to the game; mailbox presents without a vsync wait, which keeps latency
     * low and the frame pacing even. The driver id decides whether the guest
     * sees Mesa Turnip (bundled) or the phone's own Vulkan driver.
     */
    public static String graphicsDriverConfig() {
        return graphicsDriverConfig(VRAM_MB, defaultGraphicsDriver());
    }

    public static String graphicsDriverConfig(int vramMb, String driverId) {
        return "vulkanVersion=1.3" +
                ";version=" + (driverId == null ? "" : driverId) +
                ";blacklistedExtensions=" +
                ";maxDeviceMemory=" + vramMb +
                ";presentMode=mailbox" +
                ";syncFrame=0" +
                ";disablePresentWait=0" +
                ";resourceType=auto" +
                ";bcnEmulation=auto" +
                ";bcnEmulationType=compute" +
                ";bcnEmulationCache=0" +
                ";gpuName=Device";
    }

    /** Turnip when the device is Adreno and the bundled driver really works. */
    public static String defaultGraphicsDriver() {
        try {
            if (GPUInformation.isDriverSupported(TURNIP_DRIVER, null)) return TURNIP_DRIVER;
        }
        catch (Throwable ignored) {
        }
        return SYSTEM_DRIVER;
    }

    /**
     * Environment variables. Ludashi's defaults are kept and only overridden
     * where there is a reason: a bigger shader cache (fewer pipeline
     * recompiles) and the Ubisoft loader overrides, which are pointless under
     * translation and only slow the start-up down.
     */
    public static String envVars() {
        EnvVars vars = new EnvVars();
        vars.putAll(Container.DEFAULT_ENV_VARS);
        vars.put("MESA_SHADER_CACHE_MAX_SIZE", "1024MB");
        vars.put("WINEESYNC", "1");
        vars.put("WINEDLLOVERRIDES", "uplay_r1_loader64=d;upc_r2_loader64=d");
        return vars.toString();
    }

    /**
     * The CPU list the guest is pinned to. "auto" keeps the game off the
     * little cores, which is where frame-time spikes come from: on this class
     * of phone the little cores are roughly half the speed of the big ones and
     * FEXCore translation is entirely CPU bound.
     */
    public static String cpuList(String mode) {
        if (CPU_ALL.equals(mode)) return allCores();
        if (CPU_PRIME.equals(mode)) return primeCore();
        return bigCores();
    }

    /** Every core the process may use. */
    public static String allCores() {
        int count = Runtime.getRuntime().availableProcessors();
        StringBuilder list = new StringBuilder();
        for (int i = 0; i < count; i++) {
            if (list.length() > 0) list.append(',');
            list.append(i);
        }
        return list.toString();
    }

    /**
     * The big cores, found from the kernel's capacity values. A core counts as
     * big when it is within 30% of the fastest core, which on the 8s Gen 3
     * means the four Cortex-X2 plus the Cortex-X3.
     */
    public static String bigCores() {
        List<Integer> cores = new ArrayList<>();
        int maxCapacity = 0;
        for (int i = 0; i < Runtime.getRuntime().availableProcessors(); i++) {
            int capacity = cpuCapacity(i);
            if (capacity > 0) {
                cores.add(i);
                maxCapacity = Math.max(maxCapacity, capacity);
            }
        }
        if (cores.isEmpty() || maxCapacity == 0) return allCores();

        StringBuilder list = new StringBuilder();
        for (int core : cores) {
            int capacity = cpuCapacity(core);
            if (capacity * 10 < maxCapacity * 7) continue;
            if (list.length() > 0) list.append(',');
            list.append(core);
        }
        return list.length() > 0 ? list.toString() : allCores();
    }

    /** The single fastest core. */
    public static String primeCore() {
        int best = 0;
        int bestCapacity = 0;
        for (int i = 0; i < Runtime.getRuntime().availableProcessors(); i++) {
            int capacity = cpuCapacity(i);
            if (capacity > bestCapacity) {
                bestCapacity = capacity;
                best = i;
            }
        }
        return String.valueOf(best);
    }

    private static int cpuCapacity(int core) {
        File file = new File("/sys/devices/system/cpu/cpu" + core + "/cpu_capacity");
        try {
            if (!file.canRead()) return 0;
            String value = FileUtils.readString(file).trim();
            return value.isEmpty() ? 0 : Integer.parseInt(value);
        }
        catch (Exception e) {
            return 0;
        }
    }

    public static JSONObject containerData() {
        return containerData(VRAM_MB, CPU_AUTO, defaultGraphicsDriver());
    }

    public static JSONObject containerData(int vramMb, String cpuMode, String graphicsDriver) {
        try {
            JSONObject data = new JSONObject();
            data.put("name", CONTAINER_NAME);
            data.put("screenSize", SCREEN_SIZE);
            data.put("emulator", Container.DEFAULT_EMULATOR);   // "FEXCore"
            data.put("fexcorePreset", FEXCORE_PRESET);
            data.put("fexcoreVersion", FEXCORE_VERSION);
            data.put("wineVersion", MAIN_WINE);
            data.put("graphicsDriver", Container.DEFAULT_GRAPHICS_DRIVER);
            data.put("graphicsDriverConfig", graphicsDriverConfig(vramMb, graphicsDriver));
            data.put("dxwrapper", Container.DEFAULT_DXWRAPPER);
            data.put("dxwrapperConfig", dxwrapperConfig(BUNDLED_DXVK, FPS_CAP, vramMb));
            data.put("audioDriver", Container.DEFAULT_AUDIO_DRIVER);
            data.put("wincomponents", Container.DEFAULT_WINCOMPONENTS);
            data.put("envVars", envVars());
            data.put("startupSelection", Container.STARTUP_SELECTION_ESSENTIAL);

            String cpuList = cpuList(cpuMode);
            data.put("cpuList", cpuList);
            data.put("cpuListWoW64", cpuList);
            // Wine is told the real topology so it does not size its thread
            // pools for cores the guest may not use.
            data.put("syncCpuTopology", true);
            return data;
        }
        catch (JSONException e) {
            return new JSONObject();
        }
    }

    // ------------------------------------------------------------------ DXVK

    /** True when the given DXVK build is already installed as content. */
    public static boolean isDxvkInstalled(ContentsManager manager, String versionName) {
        return installedDxvkVersion(manager, versionName) != null;
    }

    /** The version name of an installed DXVK content profile, or null. */
    public static String installedDxvkVersion(ContentsManager manager, String versionName) {
        // The installed profiles live on disk; without this the list is empty
        // and the build would be downloaded again on every launch.
        manager.syncContents();
        List<ContentProfile> profiles = manager.getInstalledProfiles(ContentProfile.ContentType.CONTENT_TYPE_DXVK);
        if (profiles == null) return null;
        for (ContentProfile profile : profiles) {
            if (versionName.equals(profile.verName)) return profile.verName;
        }
        return null;
    }

    /**
     * Downloads and installs a DXVK content package.
     *
     * ContentsManager.extraContentFile() only unpacks the archive into a
     * temporary directory; finishInstallContent() is what actually moves it
     * into place and registers it. Both steps are required, and the temporary
     * archive may only be deleted once the install has finished.
     */
    public static void installDxvk(final ContentsManager manager, final File cacheDir,
                                   final DxvkBuild build, final Consumer<ContentProfile> onInstalled,
                                   final Consumer<String> onFailed) {
        new Thread(() -> {
            final File archive;
            try {
                archive = File.createTempFile("wd2-dxvk-", ".wcp", cacheDir);
            }
            catch (Exception e) {
                onFailed.accept(e.getMessage() != null ? e.getMessage() : e.toString());
                return;
            }

            try {
                if (!Downloader.downloadFile(build.url, archive)) {
                    throw new IOException("Download failed: " + build.url);
                }
                manager.extraContentFile(Uri.fromFile(archive), new ContentsManager.OnInstallFinishedCallback() {
                    @Override
                    public void onFailed(ContentsManager.InstallFailedReason reason, Exception e) {
                        Log.w(TAG, "DXVK package rejected: " + reason, e);
                        archive.delete();
                        onFailed.accept("DXVK package rejected (" + reason + ")");
                    }

                    @Override
                    public void onSucceed(ContentProfile profile) {
                        // The archive is only unpacked at this point; it still has to be installed.
                        manager.finishInstallContent(profile, new ContentsManager.OnInstallFinishedCallback() {
                            @Override
                            public void onFailed(ContentsManager.InstallFailedReason reason, Exception e) {
                                Log.w(TAG, "DXVK install failed: " + reason, e);
                                archive.delete();
                                // ERROR_EXIST means the build is already in place, which is a success.
                                if (reason == ContentsManager.InstallFailedReason.ERROR_EXIST) {
                                    onInstalled.accept(profile);
                                }
                                else {
                                    onFailed.accept("DXVK install failed (" + reason + ")");
                                }
                            }

                            @Override
                            public void onSucceed(ContentProfile installed) {
                                Log.d(TAG, "DXVK installed: " + installed.verName);
                                archive.delete();
                                onInstalled.accept(installed);
                            }
                        });
                    }
                });
            }
            catch (Exception e) {
                Log.w(TAG, "DXVK install failed", e);
                archive.delete();
                onFailed.accept(e.getMessage() != null ? e.getMessage() : e.toString());
            }
        }).start();
    }

    // -------------------------------------------------------------- shortcut

    /**
     * Writes the game's .desktop shortcut into the container's desktop folder.
     *
     * The Exec line has the exact shape Ludashi's own file manager writes
     * (env WINEPREFIX=... wine "<host path>"), because that is the form
     * the launcher understands: it takes everything after "wine " as the
     * program and rebuilds the command as
     * "winhandler.exe /dir <folder> <exe>".
     *
     * The path must therefore be the path on the phone, not a path inside the
     * container: Wine turns that folder into a drive letter through the
     * container's drive mapping (F: = /storage/emulated/0), while a path such
     * as /home/xuser-3/... does not exist on the phone at all and the game
     * would never start.
     */
    public static void writeShortcut(Context context, Container container) throws Exception {
        File desktopDir = container.getDesktopDir();
        if (!desktopDir.isDirectory() && !desktopDir.mkdirs()) throw new IOException("Cannot create " + desktopDir);
        File file = new File(desktopDir, SHORTCUT_NAME);

        String wineHome = wineHome(context, container);
        String execPath = GAME_DIR + "/" + GAME_EXE;

        String content = "[Desktop Entry]\n" +
                "Name=Watch Dogs 2\n" +
                "Exec=env WINEPREFIX=\"" + wineHome + "/.wine\" wine \"" + execPath + "\"\n" +
                "Type=Application\n" +
                "Icon=steam_icon_447040\n" +
                "container_id:" + container.id + "\n" +
                "\n[Extra Data]\n" +
                "emulator=" + container.getEmulator() + "\n" +
                (container.getFEXCoreVersion() != null && !container.getFEXCoreVersion().isEmpty()
                        ? "fexcoreVersion=" + container.getFEXCoreVersion() + "\n" : "") +
                "fexcorePreset=" + container.getFEXCorePreset() + "\n" +
                "forceSsbs=" + (container.isForceSsbs() ? "1" : "0") + "\n" +
                "screenSize=" + container.getScreenSize() + "\n" +
                "graphicsDriver=" + container.getGraphicsDriver() + "\n" +
                "graphicsDriverConfig=" + container.getGraphicsDriverConfig() + "\n" +
                "dxwrapper=" + container.getDXWrapper() + "\n" +
                "dxwrapperConfig=" + container.getDXWrapperConfig() + "\n" +
                "wincomponents=" + container.getWinComponents() + "\n" +
                "envVars=" + container.getEnvVars() + "\n" +
                "startupSelection=" + container.getStartupSelection() + "\n";
        FileUtils.writeString(file, content);
    }

    /**
     * The container's home as seen from inside the Linux namespace, e.g. /home/xuser-3.
     */
    private static String wineHome(Context context, Container container) {
        String imagefsPath = normalize(new File(context.getFilesDir(), "imagefs").getAbsolutePath());
        String rootPath = normalize(container.getRootDir().getAbsolutePath());
        return rootPath.startsWith(imagefsPath) ? rootPath.substring(imagefsPath.length()) : ImageFs.HOME_PATH;
    }

    private static String normalize(String path) {
        if (path == null) return "";
        String result = path.replaceAll("/{2,}", "/");
        while (result.length() > 1 && result.endsWith("/")) result = result.substring(0, result.length() - 1);
        return result;
    }

    // ------------------------------------------------------- in-game profile

    /** Where the game keeps its own settings inside the prefix. */
    public static File gamerProfileFile(Container container) {
        return new File(container.getRootDir(), ".wine/drive_c/users/" + ImageFs.USER +
                "/Documents/My Games/Watch_Dogs 2/WD2_GamerProfile.xml");
    }

    /** Rendering options that cost the most on a phone, set to the lowest level. */
    private static final String[] LOW_QUALITY = {
            "EnvironmentQuality", "AntiPortalQuality", "PostFxQuality",
            "WaterQuality", "ParaboloidReflectionQuality", "ScreenspaceReflectionQuality",
            "DepthPassQuality", "VegetationQuality", "TerrainQuality", "GeometryQuality",
            "ShadowQuality", "ParticlesQuality", "ConfettiQuality",
    };

    /**
     * Applies the performance profile to the game's own settings file.
     *
     * The file is written by the game itself, so only attributes that already
     * exist are rewritten - inventing entries risks a config the game rejects.
     * DeferredFxQuality is the one exception: PCGamingWiki documents adding it
     * next to ConfettiQuality when it is missing.
     *
     * The first time a profile is seen, the expensive rendering options are
     * dropped to their lowest level and a marker file is left behind. From
     * then on only the resolution, the frame cap and the frame pacing options
     * are enforced, so quality changes made inside the game survive.
     *
     * Returns true when the file was found and patched.
     */
    public static boolean applyGamerProfile(Container container) {
        File file = gamerProfileFile(container);
        if (!file.isFile()) return false;
        File marker = new File(file.getParentFile(), file.getName() + ".wd2-tuned");
        try {
            String xml = FileUtils.readString(file);
            String patched = xml;

            // Frame pacing, always enforced: these are what make the frame
            // time flat rather than the image cheap.
            patched = setAttribute(patched, "MaxDriverBufferedFrames", "1");
            patched = setAttribute(patched, "VSync", "0");
            patched = setAttribute(patched, "Smoothness", "0");
            patched = setAttribute(patched, "ForceAspectRatio", "1.777777777777778");

            String[] size = container.getScreenSize().split("x");
            if (size.length == 2) {
                // ResolutionX/Y is the resolution the game renders at;
                // Window/Fullscreen only describe the window.
                patched = setAttribute(patched, "ResolutionX", size[0]);
                patched = setAttribute(patched, "ResolutionY", size[1]);
                patched = setAttribute(patched, "WindowWidth", size[0]);
                patched = setAttribute(patched, "WindowHeight", size[1]);
                patched = setAttribute(patched, "FullscreenWidth", size[0]);
                patched = setAttribute(patched, "FullscreenHeight", size[1]);
            }

            // The engine's own limiter is better than a present-only cap: it
            // also stops the simulation and the rendering work, which is what
            // keeps the phone cool enough to hold the frame rate.
            String cap = new KeyValueSet(container.getDXWrapperConfig()).get("framerate");
            if (cap != null && !cap.isEmpty() && !cap.equals("0"))
                patched = setAttribute(patched, "FpsLimit", cap);

            if (!marker.isFile()) {
                patched = setAttribute(patched, "Quality", "pc_custom");
                for (String key : LOW_QUALITY) patched = setAttribute(patched, key, "pc_0");
                // Textures cost memory rather than frame time, so keep them one
                // step above the floor to avoid a muddy image for no gain.
                patched = setAttribute(patched, "TextureQuality", "pc_1");
                patched = setAttribute(patched, "TextureResolutionQuality", "pc_1");
                patched = setAttribute(patched, "AAMode", "0");
                patched = setAttribute(patched, "AOMode", "0");
                patched = setAttribute(patched, "MultiSampleMode", "0");
                patched = setAttribute(patched, "TemporalFiltering", "0");
                patched = setAttribute(patched, "HeadlightShadowsLevel", "0");
                patched = setAttribute(patched, "DepthOfField", "0");
                patched = setAttribute(patched, "MotionBlur", "0");
                patched = setAttribute(patched, "Bloom", "0");
                patched = setAttribute(patched, "OptimizedDepthOfField", "1");
                patched = setAttribute(patched, "OptimizedMotionBlur", "0");
                patched = setAttribute(patched, "SuperSampling", "0");
                patched = setAttribute(patched, "HDR", "1");
                // The documented fix for Disrupt's frame drops.
                patched = setAttribute(patched, "DeferredFxQuality", "pc");
            }

            if (!patched.equals(xml)) {
                FileUtils.writeString(file, patched);
                Log.d(TAG, "Patched WD2_GamerProfile.xml");
            }
            if (!marker.isFile()) FileUtils.writeString(marker, "low quality applied once\n");
            return true;
        }
        catch (Exception e) {
            Log.w(TAG, "Unable to patch WD2_GamerProfile.xml", e);
            return false;
        }
    }

    /**
     * Rewrites an existing attribute; adds DeferredFxQuality if it is absent.
     *
     * The look-behind matters: a bare Quality="..." pattern would also match
     * the tail of EnvironmentQuality="..." and rewrite every quality option.
     */
    private static String setAttribute(String xml, String key, String value) {
        String pattern = "(?<![A-Za-z0-9_])" + Pattern.quote(key) + "=\"[^\"]*\"";
        if (Pattern.compile(pattern).matcher(xml).find()) {
            return xml.replaceAll(pattern, Matcher.quoteReplacement(key + "=\"" + value + "\""));
        }
        if (!key.equals("DeferredFxQuality")) return xml;
        // PCGamingWiki: create it right next to ConfettiQuality in the quality section.
        Matcher confetti = Pattern.compile("ConfettiQuality=\"[^\"]*\"").matcher(xml);
        if (confetti.find()) {
            return xml.substring(0, confetti.end()) + " " + key + "=\"" + value + "\"" + xml.substring(confetti.end());
        }
        return xml;
    }
}
