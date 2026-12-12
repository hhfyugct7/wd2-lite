package com.winlator.cmod.wd2;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.core.DefaultVersion;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Watch Dogs 2 profile for this fork (Winlator Ludashi 5.0 base).
 *
 * The game runs as x86-64 Windows code translated by FEXCore into an ARM64EC
 * Proton 11 prefix - the fast path on Snapdragon. Box64 is not used.
 */
public abstract class WD2Profile {
    public static final String CONTAINER_NAME = "Watch Dogs 2";
    public static final String GAME_DIR = "/storage/emulated/0/Download/Watch-Dogs-2/Watch Dogs 2";
    public static final String GAME_EXE = "bin/WatchDogs2.exe";
    public static final String SHORTCUT_NAME = "Watch Dogs 2.desktop";
    public static final String MAIN_WINE = "proton-11.0-7-arm64ec";

    public static final String SCREEN_SIZE = "1280x720";
    public static final String FPS_CAP = "30";

    /**
     * FEXCore Intermediate keeps single-threaded TSO (the Disrupt engine relies
     * on it) and drops the vector/memcpy TSO checks that only cost time.
     * PERFORMANCE turns TSO off completely: faster, but some engines misbehave.
     */
    public static final String FEXCORE_PRESET = "INTERMEDIATE";

    /**
     * DXVK capped at 30 fps for frame pacing; async shader compilation left off
     * so compile cost is paid up front instead of as hitches mid-drive.
     *
     * Note: this is the x86_64 DXVK the APK bundles, so under the arm64ec
     * prefix DXVK itself runs translated. An arm64ec DXVK package (installed
     * from Contents) runs it natively and is faster - the settings screen says so.
     */
    public static String dxwrapperConfig() {
        return "version=" + DefaultVersion.DXVK +
            ",framerate=" + FPS_CAP +
            ",async=0,asyncCache=0" +
            ",vkd3dVersion=" + DefaultVersion.VKD3D +
            ",vkd3dLevel=12_1" +
            ",ddrawrapper=none" +
            ",csmt=3" +
            ",videoMemorySize=2048";
    }

    /**
     * Wrapper (Vortek) config. maxDeviceMemory caps the Vulkan memory pool the
     * wrapper exposes, which keeps FEX's JIT cache + Proton + the game in RAM.
     * presentMode mailbox avoids double-buffered stalls in the open world.
     */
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
        // Turnip on Adreno a7xx: noconform skips conformance paths the game
        // never triggers; sysmem avoids GMEM pressure in a streaming world.
        return "TU_DEBUG=noconform,sysmem " +
               "MESA_SHADER_CACHE_DISABLE=false " +
               "MESA_SHADER_CACHE_MAX_SIZE=1024MB " +
               "WINEESYNC=1 " +
               "WINEDLLOVERRIDES=uplay_r1_loader64=d;upc_r2_loader64=d";
    }

    /** Container JSON for ContainerManager.createContainerAsync (wineVersion is mandatory there). */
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

    /** Writes the game's .desktop shortcut into the container's desktop folder. */
    public static void writeShortcut(Container container) throws Exception {
        java.io.File desktopDir = container.getDesktopDir();
        if (!desktopDir.isDirectory() && !desktopDir.mkdirs()) throw new java.io.IOException("Cannot create " + desktopDir);
        java.io.File file = new java.io.File(desktopDir, SHORTCUT_NAME);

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
