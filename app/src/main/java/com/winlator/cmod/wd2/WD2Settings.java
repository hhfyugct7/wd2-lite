package com.winlator.cmod.wd2;

import android.content.Context;
import android.content.SharedPreferences;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.contentdialog.GraphicsDriverConfigDialog;
import com.winlator.cmod.fexcore.FEXCorePreset;

import java.util.HashMap;
import java.util.Map;

/**
 * The WD2 tuning values.
 *
 * They live in the shared preferences and are written into the container
 * before every launch, so the Tuning screen and the launcher can never drift
 * apart.
 */
public class WD2Settings {
    public static final String PREFS = "wd2_prefs";

    public static final String KEY_DXVK_BUILD = "dxvk_build";       // index into DXVK_BUILDS, -1 = bundled
    public static final String KEY_SCREEN_SIZE = "screen_size";
    public static final String KEY_FPS_CAP = "fps_cap";
    public static final String KEY_VRAM = "vram";
    public static final String KEY_FEX_PRESET = "fex_preset";
    public static final String KEY_FORCE_SSBS = "force_ssbs";
    public static final String KEY_DRIVER = "graphics_driver";
    public static final String KEY_CPU = "cpu_mode";

    public int dxvkBuild = 0;
    public String screenSize = WD2Profile.SCREEN_SIZE;
    public String fpsCap = WD2Profile.FPS_CAP;
    public int vramMb = WD2Profile.VRAM_MB;
    public String fexcorePreset = WD2Profile.FEXCORE_PRESET;
    public boolean forceSsbs = true;
    public String graphicsDriver = WD2Profile.defaultGraphicsDriver();
    public String cpuMode = WD2Profile.CPU_AUTO;

    public static WD2Settings load(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        WD2Settings settings = new WD2Settings();
        settings.dxvkBuild = prefs.getInt(KEY_DXVK_BUILD, 0);
        settings.screenSize = prefs.getString(KEY_SCREEN_SIZE, WD2Profile.SCREEN_SIZE);
        settings.fpsCap = prefs.getString(KEY_FPS_CAP, WD2Profile.FPS_CAP);
        settings.vramMb = prefs.getInt(KEY_VRAM, WD2Profile.VRAM_MB);
        settings.fexcorePreset = prefs.getString(KEY_FEX_PRESET, WD2Profile.FEXCORE_PRESET);
        settings.forceSsbs = prefs.getBoolean(KEY_FORCE_SSBS, true);
        settings.graphicsDriver = prefs.getString(KEY_DRIVER, WD2Profile.defaultGraphicsDriver());
        settings.cpuMode = prefs.getString(KEY_CPU, WD2Profile.CPU_AUTO);
        return settings;
    }

    public void save(Context context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putInt(KEY_DXVK_BUILD, dxvkBuild)
                .putString(KEY_SCREEN_SIZE, screenSize)
                .putString(KEY_FPS_CAP, fpsCap)
                .putInt(KEY_VRAM, vramMb)
                .putString(KEY_FEX_PRESET, fexcorePreset)
                .putBoolean(KEY_FORCE_SSBS, forceSsbs)
                .putString(KEY_DRIVER, graphicsDriver)
                .putString(KEY_CPU, cpuMode)
                .apply();
    }

    /** The DXVK version this configuration points at. */
    public String dxvkVersion() {
        if (dxvkBuild < 0 || dxvkBuild >= WD2Profile.DXVK_BUILDS.length) return WD2Profile.BUNDLED_DXVK;
        return WD2Profile.DXVK_BUILDS[dxvkBuild].expectedVersion;
    }

    /** The DXVK build that has to be installed for this configuration. */
    public WD2Profile.DxvkBuild dxvkContent() {
        if (dxvkBuild < 0 || dxvkBuild >= WD2Profile.DXVK_BUILDS.length) return null;
        return WD2Profile.DXVK_BUILDS[dxvkBuild];
    }

    /** Writes the tuning into the container. */
    public void applyTo(Container container) {
        // The Tuning screen owns the whole dxwrapper config for this game, so it
        // is rebuilt from the settings instead of being patched key by key.
        container.setDXWrapperConfig(WD2Profile.dxwrapperConfig(dxvkVersion(), fpsCap, vramMb));

        Map<String, String> graphics = GraphicsDriverConfigDialog.parseGraphicsDriverConfig(
                container.getGraphicsDriverConfig());
        graphics.put("maxDeviceMemory", String.valueOf(vramMb));
        graphics.put("version", graphicsDriver);
        container.setGraphicsDriverConfig(GraphicsDriverConfigDialog.toGraphicsDriverConfig(new HashMap<>(graphics)));

        container.setScreenSize(screenSize);
        container.setFEXCorePreset(fexcorePreset);
        container.setForceSsbs(forceSsbs);
        container.setEnvVars(WD2Profile.envVars());

        String cpuList = WD2Profile.cpuList(cpuMode);
        container.setCPUList(cpuList);
        container.setCPUListWoW64(cpuList);
        container.setSyncCpuTopology(true);

        if (container.getFEXCoreVersion() == null || container.getFEXCoreVersion().isEmpty()) {
            container.setFEXCoreVersion(WD2Profile.FEXCORE_VERSION);
        }
        if (container.getWineVersion() == null || container.getWineVersion().isEmpty()) {
            container.setWineVersion(WD2Profile.MAIN_WINE);
        }
    }

    /** The container creation payload for a brand new container. */
    public org.json.JSONObject containerData() {
        return WD2Profile.containerData(vramMb, cpuMode, graphicsDriver);
    }
}
