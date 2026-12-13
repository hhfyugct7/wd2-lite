package com.winlator.cmod.wd2;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.contents.ContentProfile;
import com.winlator.cmod.contents.ContentsManager;
import com.winlator.cmod.contents.Downloader;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.List;

/**
 * Watch Dogs 2 profile for this fork (Winlator Ludashi 5.0 base).
 *
 * The game runs as x86-64 Windows code translated by FEXCore into an ARM64EC
 * Proton 11 prefix - the fast path on Snapdragon. Box64 is not used.
 *
 * The DXVK build matters more than any switch here: with an arm64ec DXVK the
 * Direct3D translation runs natively next to the emulated game. The x86_64
 * DXVK bundled in the APK is run through FEX as well, so the launcher installs
 * an arm64ec build on first run instead of leaving that on the table.
 */
public abstract class WD2Profile {
    public static final String CONTAINER_NAME = "Watch Dogs 2";
    public static final String GAME_DIR = "/storage/emulated/0/Download/Watch-Dogs-2/Watch Dogs 2";
    public static final String GAME_EXE = "bin/WatchDogs2.exe";
    public static final String SHORTCUT_NAME = "Watch Dogs 2.desktop";
    public static final String MAIN_WINE = "proton-11.0-7-arm64ec";

    /**
     * arm64ec DXVK, the closest available build to the configuration reported
     * working for a full playthrough on an arm64ec prefix (DXVK 2.6 arm64ec).
     */
    public static final String DXVK_VERSION = "2.6.2-arm64ec-gplasync";
    public static final String DXVK_URL = "https://github.com/StevenMXZ/Winlator-Contents/raw/refs/heads/main/DXVK/dxvk-2.6.2-arm64ec-gplasync.wcp";

    public static final String SCREEN_SIZE = "1280x720";
    public static final String FPS_CAP = "30";

    /** FEXCore Intermediate keeps single-threaded TSO, which the Disrupt engine relies on. */
    public static final String FEXCORE_PRESET = "INTERMEDIATE";

    public static String dxwrapperConfig() {
        // async=1: the gplasync package precompiles pipelines in parallel instead of
        // stalling the frame; the person who finished the game used the async build.
        return "version=" + DXVK_VERSION +
            ",framerate=" + FPS_CAP +
            ",async=1,asyncCache=1" +
            ",vkd3dVersion=None" +
            ",vkd3dLevel=12_1" +
            ",ddrawrapper=none" +
            ",csmt=3" +
            ",videoMemorySize=2048";
    }

    /** Wrapper config: 2 GB reported VRAM matches the working report; mailbox avoids present stalls. */
    public static String graphicsDriverConfig() {
        return "vulkanVersion=1.3" +
            ";version=" +
            ";blacklistedExtensions=" +
            ";maxDeviceMemory=2048" +
            ";presentMode=mailbox" +
            ";syncFrame=0" +
            ";disablePresentWait=0" +
            ";resourceType=auto" +
            ";bcnEmulation=auto" +
            ";bcnEmulationType=compute" +
            ";bcnEmulationCache=0" +
            ";gpuName=Device";
    }

    public static String envVars() {
        return "TU_DEBUG=noconform,sysmem " +
               "MESA_SHADER_CACHE_DISABLE=false " +
               "MESA_SHADER_CACHE_MAX_SIZE=1024MB " +
               "WINEESYNC=1 " +
               "WINEDLLOVERRIDES=uplay_r1_loader64=d;upc_r2_loader64=d";
    }

    public static JSONObject containerData() {
        try {
            JSONObject data = new JSONObject();
            data.put("name", CONTAINER_NAME);
            data.put("screenSize", SCREEN_SIZE);
            data.put("emulator", Container.DEFAULT_EMULATOR);   // "FEXCore"
            data.put("fexcorePreset", FEXCORE_PRESET);
            data.put("wineVersion", MAIN_WINE);
            data.put("graphicsDriver", Container.DEFAULT_GRAPHICS_DRIVER);
            data.put("graphicsDriverConfig", graphicsDriverConfig());
            data.put("dxwrapper", Container.DEFAULT_DXWRAPPER);
            data.put("dxwrapperConfig", dxwrapperConfig());
            data.put("audioDriver", Container.DEFAULT_AUDIO_DRIVER);
            data.put("wincomponents", Container.DEFAULT_WINCOMPONENTS);
            data.put("envVars", envVars());
            data.put("startupSelection", Container.STARTUP_SELECTION_ESSENTIAL);
            return data;
        }
        catch (JSONException e) {
            return new JSONObject();
        }
    }

    /** True when the arm64ec DXVK from WD2Profile is already installed as content. */
    public static boolean isArm64EcDxvkInstalled(ContentsManager manager) {
        List<ContentProfile> profiles = manager.getInstalledProfiles(ContentProfile.ContentType.CONTENT_TYPE_DXVK);
        if (profiles == null) return false;
        for (ContentProfile profile : profiles) {
            if (DXVK_VERSION.equals(profile.verName)) return true;
        }
        return false;
    }

    /**
     * Downloads and installs the arm64ec DXVK package. Runs off the main thread;
     * the callback reports the outcome on the calling thread.
     */
    public static void installArm64EcDxvk(final ContentsManager manager, final File cacheDir, final java.util.function.Consumer<String> onDone) {
        new Thread(() -> {
            File output = null;
            String error = null;
            try {
                output = File.createTempFile("wd2-dxvk-", ".wcp", cacheDir);
                if (!Downloader.downloadFile(DXVK_URL, output)) throw new java.io.IOException("Download failed");
                manager.extraContentFile(android.net.Uri.fromFile(output), new ContentsManager.OnInstallFinishedCallback() {
                    @Override
                    public void onFailed(ContentsManager.InstallFailedReason reason, Exception e) {
                        android.util.Log.e("WD2Profile", "arm64ec DXVK install failed: " + reason, e);
                    }

                    @Override
                    public void onSucceed(ContentProfile profile) {
                        android.util.Log.d("WD2Profile", "arm64ec DXVK installed: " + profile.verName);
                    }
                });
            }
            catch (Exception e) {
                error = e.getMessage() != null ? e.getMessage() : e.toString();
            }
            finally {
                if (output != null) output.delete();
            }
            final String failure = error;
            onDone.accept(failure);
        }).start();
    }

    /** Writes the game's .desktop shortcut into the container's desktop folder. */
    public static void writeShortcut(Container container) throws Exception {
        File desktopDir = container.getDesktopDir();
        if (!desktopDir.isDirectory() && !desktopDir.mkdirs()) throw new java.io.IOException("Cannot create " + desktopDir);
        File file = new File(desktopDir, SHORTCUT_NAME);

        String execPath = GAME_DIR + "/" + GAME_EXE;
        String execDir = execPath.substring(0, execPath.lastIndexOf('/'));
        String filename = execPath.substring(execPath.lastIndexOf('/') + 1);

        String content = "[Desktop Entry]\n" +
            "Name=Watch Dogs 2\n" +
            "Exec=wine start /dir " + com.winlator.cmod.core.StringUtils.escapeDOSPath(execDir) + " \"" + filename + "\"\n" +
            "Icon=steam_icon_447040\n" +
            "Type=Application\n" +
            "\n[Extra Data]\n" +
            "emulator=FEXCore\n" +
            "fexcorePreset=" + FEXCORE_PRESET + "\n" +
            "screenSize=" + SCREEN_SIZE + "\n" +
            "dxwrapperConfig=" + dxwrapperConfig() + "\n" +
            "graphicsDriverConfig=" + graphicsDriverConfig() + "\n" +
            "envVars=" + envVars() + "\n";
        com.winlator.cmod.core.FileUtils.writeString(file, content);
    }
}
