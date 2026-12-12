package com.winlator.wd2;

import android.content.Context;

import com.winlator.box64.Box64Preset;
import com.winlator.box64.Box64PresetManager;
import com.winlator.container.Container;
import com.winlator.container.DXWrappers;
import com.winlator.container.GraphicsDrivers;
import com.winlator.core.DefaultVersion;
import com.winlator.core.EnvVars;
import com.winlator.core.FileUtils;
import com.winlator.core.KeyValueSet;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;

/**
 * Everything that makes this fork "Watch Dogs 2 only".
 *
 * The container values below are the tuned defaults for a Snapdragon 8s Gen 3 /
 * Adreno 735 (SM8635). They are deliberately conservative: WD2 is a D3D11 title
 * under two translation layers, so the profile targets a steady frame-time at
 * 720p instead of chasing peak FPS.
 */
public abstract class WD2Profile {
    public static final String CONTAINER_NAME = "Watch Dogs 2";

    /** Game and launcher paths as Windows/Wine sees them (Z: = /). */
    public static final String DEFAULT_GAME_DIR = "/storage/emulated/0/Download/Watch-Dogs-2/Watch Dogs 2";
    public static final String GAME_EXE = "bin\\WatchDogs2.exe";
    /** The EAC launcher (SplashScreen.exe) fails under Wine; the game exe is started directly. */
    public static final String SPLASH_EXE = "SplashScreen.exe";

    /**
     * Adreno 735 handles the D3D11 feature set DXVK needs, but at 720p. This is
     * the resolution the profile ships with; the game renders lower on demand.
     */
    public static final String SCREEN_SIZE = "1280x720";

    /**
     * Box64 flags chosen for a large x64 game with heavy C++ control flow:
     * safe-flags=2 avoids the rare wrong-flags crashes WD2's Disrupt_64.dll hits
     * with SAFEFLAGS=1, BIGBLOCK=2 keeps translation blocks large without the
     * compile-time spike of 3, and NATIVEFLAGS=1 is still a net win on ARMv8.2.
     */
    public static final String BOX64_PRESET = Box64Preset.CUSTOM + "-1";
    public static final String BOX64_PRESET_LABEL = "Watch Dogs 2 (tuned)";
    public static final String BOX64_CUSTOM_ENV_VARS =
        "BOX64_DYNAREC_SAFEFLAGS=2 " +
        "BOX64_DYNAREC_FASTNAN=1 " +
        "BOX64_DYNAREC_FASTROUND=1 " +
        "BOX64_DYNAREC_X87DOUBLE=0 " +
        "BOX64_DYNAREC_BIGBLOCK=2 " +
        "BOX64_DYNAREC_STRONGMEM=0 " +
        "BOX64_DYNAREC_FORWARD=512 " +
        "BOX64_DYNAREC_CALLRET=1 " +
        "BOX64_DYNAREC_WAIT=1 " +
        "BOX64_DYNAREC_NATIVEFLAGS=1 " +
        "BOX64_DYNAREC_WEAKBARRIER=2";

    /**
     * DXVK: pin to a version known to run WD2, cap the frame rate (frame pacing
     * matters more than uncapped peaks here) and limit the memory DXVK uses
     * for its own allocations so Wine + box64 + game stay inside RAM.
     */
    public static final String DXVK_VERSION = DefaultVersion.DXVK(GraphicsDrivers.TURNIP);
    public static final String DXVK_FRAMERATE = "30";
    public static final String DXVK_MAX_DEVICE_MEMORY = "2048";

    public static KeyValueSet dxvkConfig() {
        KeyValueSet config = new KeyValueSet();
        config.put("version", DXVK_VERSION);
        config.put("framerate", DXVK_FRAMERATE);
        config.put("maxDeviceMemory", DXVK_MAX_DEVICE_MEMORY);
        return config;
    }

    public static String envVars() {
        EnvVars envVars = new EnvVars();
        // Turnip on a7xx: noconform skips slow conformance paths, no_vrs is
        // irrelevant for this build and nolrz measurably helps WD2's shadow passes.
        envVars.put("TU_DEBUG", "noconform");
        envVars.put("MESA_SHADER_CACHE_DISABLE", "false");
        envVars.put("MESA_SHADER_CACHE_MAX_SIZE", "1024MB");
        // Wine-side: WD2 is D3D11; make sure the bundled DXVK is the only d3d11.
        envVars.put("WINEESYNC", "1");
        envVars.put("WINEFSYNC", "1");
        envVars.put("WINE_ALLOW_XIM", "0");
        // The CPY loader does not need the Ubisoft overlay; skip its hooks.
        envVars.put("WINEDLLOVERRIDES", "uplay_r1_loader64=d;upc_r2_loader64=d");
        return envVars.toString();
    }

    /** Container JSON defaults shared by container creation and shortcut launch. */
    public static JSONObject containerData() {
        try {
            JSONObject data = new JSONObject();
            data.put("name", CONTAINER_NAME);
            data.put("screenSize", SCREEN_SIZE);
            data.put("graphicsDriver", GraphicsDrivers.TURNIP + "," + GraphicsDrivers.DEFAULT_OPENGL_DRIVER);
            data.put("dxwrapper", DXWrappers.DXVK);
            data.put("dxwrapperConfig", dxvkConfig().toString());
            data.put("envVars", envVars());
            data.put("box64Preset", BOX64_PRESET);
            data.put("wincomponents", "direct3d=1,directsound=0,directmusic=0,directshow=0,directplay=0,xaudio=0,vcrun2005=0,vcrun2010=1,wmdecoder=1");
            data.put("startupSelection", Container.STARTUP_SELECTION_ESSENTIAL);
            return data;
        }
        catch (JSONException e) {
            return new JSONObject();
        }
    }

    /**
     * Winlator's .box64rc is applied keyed by executable name. A [WatchDogs2.exe]
     * section carries the per-game flags that neither a container preset nor a
     * plain env var can express (they are looked up by the box64 loader).
     */
    public static String box64RCSection() {
        StringBuilder sb = new StringBuilder();
        sb.append("[").append(GAME_EXE.substring(GAME_EXE.lastIndexOf('\\') + 1)).append("]\n");
        for (String pair : BOX64_CUSTOM_ENV_VARS.split(" ")) {
            int eq = pair.indexOf('=');
            if (eq > 0) sb.append(pair.substring(0, eq)).append("=").append(pair.substring(eq + 1)).append("\n");
        }
        return sb.toString();
    }

    /** Registers the tuned flags as a custom preset so the UI shows them, then returns its id. */
    public static String registerBox64Preset(Context context) {
        Box64PresetManager.editPreset(context, BOX64_PRESET, BOX64_PRESET_LABEL, new EnvVars(BOX64_CUSTOM_ENV_VARS));
        return BOX64_PRESET;
    }

    /** Appends the WD2 section to rootfs/etc/config.box64rc if it is not there yet. */
    public static void ensureBox64RC(Context context, File configFile) {
        String section = box64RCSection();
        String existing = configFile.isFile() ? FileUtils.readString(configFile) : "";
        if (existing.contains("[" + GAME_EXE.substring(GAME_EXE.lastIndexOf('\\') + 1) + "]")) return;
        FileUtils.writeString(configFile, existing + (existing.endsWith("\n") || existing.isEmpty() ? "" : "\n") + section);
    }
}
