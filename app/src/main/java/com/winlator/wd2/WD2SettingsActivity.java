package com.winlator.wd2;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;

import com.winlator.R;
import com.winlator.box64.Box64PresetManager;
import com.winlator.container.Container;
import com.winlator.container.ContainerManager;
import com.winlator.container.GraphicsDrivers;
import com.winlator.core.AppUtils;
import com.winlator.core.DefaultVersion;
import com.winlator.core.GeneralComponents;
import com.winlator.core.KeyValueSet;
import com.winlator.widget.SeekBar;

import java.io.File;

/**
 * Minimal tuning screen. Every change is written straight to the WD2 container,
 * so there is no separate profile model that can drift from what the game runs.
 */
public class WD2SettingsActivity extends AppCompatActivity {
    private static final String[] SCREEN_SIZES = {"960x540", "1024x576", "1280x720", "1600x900", "1920x1080"};

    private Container container;
    private Spinner sScreenSize;
    private SeekBar sbFramerate;
    private Spinner sBox64Preset;
    private Spinner sGraphicsDriver;
    private SeekBar sbMemory;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_wd2_settings);

        container = findContainer();

        sScreenSize = findViewById(R.id.SScreenSize);
        sScreenSize.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, SCREEN_SIZES));
        sbFramerate = findViewById(R.id.SBFramerate);
        sbFramerate.setMinValue(0);
        sbFramerate.setMaxValue(60);
        sbFramerate.setStep(1);
        sbFramerate.setSuffix(" fps  (0 = uncapped)");
        sBox64Preset = findViewById(R.id.SBox64Preset);
        sGraphicsDriver = findViewById(R.id.SGraphicsDriver);
        sGraphicsDriver.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, new String[]{"Turnip", "Vortek"}));
        sbMemory = findViewById(R.id.SBMemory);
        sbMemory.setMinValue(512);
        sbMemory.setMaxValue(4096);
        sbMemory.setStep(128);
        sbMemory.setSuffix(" MB");

        findViewById(R.id.BTBack).setOnClickListener((v) -> finish());
        findViewById(R.id.BTSave).setOnClickListener((v) -> save());
        findViewById(R.id.BTCheckFolder).setOnClickListener((v) -> checkGameFolder());
        findViewById(R.id.BTUpdateBox64).setOnClickListener((v) -> updateComponent(GeneralComponents.Type.BOX64, "box64_version", DefaultVersion.BOX64));
        findViewById(R.id.BTUpdateDXVK).setOnClickListener((v) -> updateComponent(GeneralComponents.Type.DXVK, "dxvk_version", DefaultVersion.DXVK()));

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
        if (container == null) {
            tvContainer.setText("No container yet. Launch the game once first.");
            sScreenSize.setEnabled(false);
            sbFramerate.setEnabled(false);
            sBox64Preset.setEnabled(false);
            sGraphicsDriver.setEnabled(false);
            sbMemory.setEnabled(false);
            checkGameFolder();
            return;
        }
        tvContainer.setText("Container: "+container.getName());

        sScreenSize.setSelection(Math.max(0, indexOf(SCREEN_SIZES, container.getScreenSize())));
        Box64PresetManager.loadSpinner(sBox64Preset, container.getBox64Preset());

        KeyValueSet dxvkConfig = new KeyValueSet(container.getDXWrapperConfig());
        sbFramerate.setValue(Float.parseFloat(dxvkConfig.get("framerate", WD2Profile.DXVK_FRAMERATE)));
        sbMemory.setValue(dxvkConfig.getInt("maxDeviceMemory", 2048));

        String vulkanDriver = GraphicsDrivers.parseIdentifiers(container.getGraphicsDriver())[0];
        sGraphicsDriver.setSelection(vulkanDriver.equals(GraphicsDrivers.VORTEK) ? 1 : 0);
        checkGameFolder();
    }

    private static int indexOf(String[] values, String value) {
        for (int i = 0; i < values.length; i++) if (values[i].equals(value)) return i;
        return -1;
    }

    private void save() {
        if (container == null) {
            finish();
            return;
        }
        try {
            container.setScreenSize(SCREEN_SIZES[sScreenSize.getSelectedItemPosition()]);
            container.setBox64Preset(Box64PresetManager.getSpinnerSelectedId(sBox64Preset));
            container.setGraphicsDriver((sGraphicsDriver.getSelectedItemPosition() == 1 ? GraphicsDrivers.VORTEK : GraphicsDrivers.TURNIP)+","+GraphicsDrivers.DEFAULT_OPENGL_DRIVER);

            KeyValueSet dxvkConfig = new KeyValueSet(container.getDXWrapperConfig());
            dxvkConfig.put("framerate", String.valueOf((int)sbFramerate.getValue()));
            dxvkConfig.put("maxDeviceMemory", String.valueOf((int)sbMemory.getValue()));
            container.setDXWrapperConfig(dxvkConfig.toString());
            container.saveData();

            // Keep the shortcut overrides in step with the container.
            WD2Profile.ensureBox64RC(this, new File(com.winlator.xenvironment.RootFS.find(this).getRootDir(), "/etc/config.box64rc"));
            AppUtils.showToast(this, "Saved. Restart the game to apply.");
        }
        catch (Exception e) {
            AppUtils.showToast(this, "Could not save: "+e.getMessage());
        }
        finish();
    }

    private void checkGameFolder() {
        File exe = new File(WD2Profile.DEFAULT_GAME_DIR, WD2Profile.GAME_EXE.replace("\\", "/"));
        File data = new File(WD2Profile.DEFAULT_GAME_DIR, "data_win64");
        TextView tvFolder = findViewById(R.id.TVFolderCheck);
        if (!exe.isFile()) {
            tvFolder.setText("Missing: "+exe.getPath());
        }
        else if (!data.isDirectory()) {
            tvFolder.setText("Missing: "+data.getPath());
        }
        else {
            tvFolder.setText("Found "+WD2Profile.GAME_EXE+" and data_win64");
        }
    }

    private void updateComponent(GeneralComponents.Type type, String preferenceKey, String defaultValue) {
        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(this);
        String version = preferences.getString(preferenceKey, defaultValue);
        GeneralComponents.extractFile(type, this, version, defaultValue);
        AppUtils.showToast(this, type+" updated to "+version);
    }
}
