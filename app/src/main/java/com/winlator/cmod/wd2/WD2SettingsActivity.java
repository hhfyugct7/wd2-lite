package com.winlator.cmod.wd2;

import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.winlator.cmod.R;
import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.ContainerManager;
import com.winlator.cmod.core.AppUtils;
import com.winlator.cmod.fexcore.FEXCorePresetManager;

import java.io.File;

/**
 * Tuning screen. Everything is written to the WD2 container so it cannot drift
 * from the launch; the DXVK build is a device-wide content choice and lives in
 * the shared preferences.
 */
public class WD2SettingsActivity extends AppCompatActivity {
    private static final String[] SCREEN_SIZES = {"960x540", "1024x576", "1280x720", "1600x900", "1920x1080"};
    private static final String[] FPS_CAPS = {"30", "45", "60", "0"};
    private static final String[] VRAM = {"4096", "3072", "2048", "0"};
    private static final String[] DRIVERS = {WD2Profile.TURNIP_DRIVER, WD2Profile.SYSTEM_DRIVER};
    private static final String[] DRIVER_LABELS = {"Mesa Turnip 27 (bundled)", "Phone's own Vulkan driver"};
    private static final String[] CPU_MODES = {WD2Profile.CPU_AUTO, WD2Profile.CPU_ALL, WD2Profile.CPU_PRIME};
    private static final String[] CPU_LABELS = {"Big cores only (recommended)", "All cores", "Prime core only"};

    private Container container;
    private WD2Settings settings;

    private Spinner sScreenSize;
    private Spinner sFexcorePreset;
    private Spinner sDxvkBuild;
    private Spinner sFpsCap;
    private Spinner sVram;
    private Spinner sDriver;
    private Spinner sCpu;
    private CheckBox cbSsbs;
    private TextView tvFolderCheck;
    private TextView tvProfileState;
    private TextView tvCpuState;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_wd2_settings);

        container = findContainer();
        settings = WD2Settings.load(this);

        sScreenSize = findViewById(R.id.SScreenSize);
        sScreenSize.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, SCREEN_SIZES));

        sFexcorePreset = findViewById(R.id.SFexcorePreset);

        String[] dxvkLabels = new String[WD2Profile.DXVK_BUILDS.length + 1];
        dxvkLabels[0] = "Bundled DXVK " + WD2Profile.BUNDLED_DXVK + " (no download)";
        for (int i = 0; i < WD2Profile.DXVK_BUILDS.length; i++) dxvkLabels[i + 1] = WD2Profile.DXVK_BUILDS[i].label;
        sDxvkBuild = findViewById(R.id.SDxvkBuild);
        sDxvkBuild.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, dxvkLabels));

        sFpsCap = findViewById(R.id.SFpsCap);
        sFpsCap.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, FPS_CAPS));

        sVram = findViewById(R.id.SVram);
        sVram.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, VRAM));

        sDriver = findViewById(R.id.SDriver);
        sDriver.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, DRIVER_LABELS));

        sCpu = findViewById(R.id.SCpu);
        sCpu.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, CPU_LABELS));
        sCpu.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, android.view.View view, int position, long id) {
                updateCpuState();
            }

            @Override
            public void onNothingSelected(android.widget.AdapterView<?> parent) {
            }
        });

        cbSsbs = findViewById(R.id.CBSsbs);
        tvFolderCheck = findViewById(R.id.TVFolderCheck);
        tvProfileState = findViewById(R.id.TVProfileState);
        tvCpuState = findViewById(R.id.TVCpuState);

        findViewById(R.id.BTBack).setOnClickListener((v) -> finish());
        findViewById(R.id.BTSave).setOnClickListener((v) -> save());
        findViewById(R.id.BTCheckFolder).setOnClickListener((v) -> checkGameFolder());
        findViewById(R.id.BTApplyProfile).setOnClickListener((v) -> applyProfileNow());

        loadValues();
    }

    private Container findContainer() {
        for (Container container : new ContainerManager(this).getContainers()) {
            if (container.getName().equals(WD2Profile.CONTAINER_NAME)) return container;
        }
        return null;
    }

    private void loadValues() {
        TextView tvContainer = findViewById(R.id.TVContainer);
        sDxvkBuild.setSelection(Math.max(0, Math.min(WD2Profile.DXVK_BUILDS.length,
                settings.dxvkBuild + 1)));
        sScreenSize.setSelection(Math.max(0, indexOf(SCREEN_SIZES, settings.screenSize)));
        sFpsCap.setSelection(Math.max(0, indexOf(FPS_CAPS, settings.fpsCap)));
        sVram.setSelection(Math.max(0, indexOf(VRAM, String.valueOf(settings.vramMb))));
        sDriver.setSelection(Math.max(0, indexOf(DRIVERS, settings.graphicsDriver)));
        sCpu.setSelection(Math.max(0, indexOf(CPU_MODES, settings.cpuMode)));
        cbSsbs.setChecked(settings.forceSsbs);
        FEXCorePresetManager.loadSpinner(sFexcorePreset, settings.fexcorePreset);

        if (container == null) {
            tvContainer.setText("No container yet. Launch the game once first.");
        }
        else {
            tvContainer.setText("Container: " + container.getName() + "  -  " + container.getEmulator() +
                    "\nWine " + container.getWineVersion() + "  -  FEXCore " + container.getFEXCoreVersion() +
                    "  -  preset " + container.getFEXCorePreset());
        }

        checkGameFolder();
        updateProfileState();
        updateCpuState();
    }

    private void setEnabled(boolean enabled) {
        sScreenSize.setEnabled(enabled);
        sFexcorePreset.setEnabled(enabled);
        sFpsCap.setEnabled(enabled);
        sVram.setEnabled(enabled);
        sDriver.setEnabled(enabled);
        sCpu.setEnabled(enabled);
        cbSsbs.setEnabled(enabled);
    }

    private static int indexOf(String[] values, String value) {
        for (int i = 0; i < values.length; i++) if (values[i].equals(value)) return i;
        return -1;
    }

    private void save() {
        settings.dxvkBuild = sDxvkBuild.getSelectedItemPosition() - 1;
        settings.screenSize = SCREEN_SIZES[sScreenSize.getSelectedItemPosition()];
        settings.fpsCap = FPS_CAPS[sFpsCap.getSelectedItemPosition()];
        settings.vramMb = Integer.parseInt(VRAM[sVram.getSelectedItemPosition()]);
        settings.graphicsDriver = DRIVERS[sDriver.getSelectedItemPosition()];
        settings.cpuMode = CPU_MODES[sCpu.getSelectedItemPosition()];
        settings.fexcorePreset = FEXCorePresetManager.getSpinnerSelectedId(sFexcorePreset);
        settings.forceSsbs = cbSsbs.isChecked();
        settings.save(this);

        if (container != null) {
            try {
                settings.applyTo(container);
                container.saveData();
                AppUtils.showToast(this, "Saved. Restart the game to apply.");
            }
            catch (Exception e) {
                AppUtils.showToast(this, "Could not save: " + e.getMessage());
            }
        }
        else {
            AppUtils.showToast(this, "Saved. It will be used when the container is created.");
        }
        finish();
    }

    /** Forces the game's own settings file to the performance profile right now. */
    private void applyProfileNow() {
        if (container == null) {
            AppUtils.showToast(this, "Launch the game once first");
            return;
        }
        boolean patched = WD2Profile.applyGamerProfile(container);
        if (patched) {
            AppUtils.showToast(this, "Performance profile applied to WD2_GamerProfile.xml");
        }
        else {
            AppUtils.showToast(this, "The game has not written its settings file yet");
        }
        updateProfileState();
    }

    private void updateProfileState() {
        if (tvProfileState == null) return;
        if (container == null) {
            tvProfileState.setText("The game writes its own settings file on the first run. Once it exists, this button turns the expensive effects off.");
            return;
        }
        File file = WD2Profile.gamerProfileFile(container);
        tvProfileState.setText(file.isFile()
                ? "Found " + file.getName() + ". The performance profile is applied automatically before every launch."
                : "Not written yet. Start the game once, then apply the profile (it will be applied automatically from the next launch).");
    }

    /** Shows which cores the guest would be pinned to. */
    private void updateCpuState() {
        if (tvCpuState == null) return;
        int mode = sCpu.getSelectedItemPosition();
        String modeId = mode >= 0 && mode < CPU_MODES.length ? CPU_MODES[mode] : WD2Profile.CPU_AUTO;
        String list = WD2Profile.cpuList(modeId);
        tvCpuState.setText("Cores used: " + list + " of " + Runtime.getRuntime().availableProcessors());
    }

    private void checkGameFolder() {
        if (tvFolderCheck == null) return;
        File exe = new File(WD2Profile.GAME_DIR, WD2Profile.GAME_EXE);
        File data = new File(WD2Profile.GAME_DIR, "data_win64");
        if (!exe.isFile()) tvFolderCheck.setText("Missing: " + exe.getPath());
        else if (!data.isDirectory()) tvFolderCheck.setText("Missing: " + data.getPath());
        else tvFolderCheck.setText("Found " + WD2Profile.GAME_EXE + " and data_win64");
    }
}
