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
import com.winlator.cmod.core.KeyValueSet;
import com.winlator.cmod.fexcore.FEXCorePresetManager;

import java.io.File;

/** Tuning screen; everything is written to the WD2 container so it cannot drift from the launch. */
public class WD2SettingsActivity extends AppCompatActivity {
    private static final String[] SCREEN_SIZES = {"960x540", "1024x576", "1280x720", "1600x900", "1920x1080"};

    private Container container;
    private Spinner sScreenSize;
    private Spinner sFexcorePreset;
    private CheckBox cbSsbs;
    private TextView tvFolderCheck;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_wd2_settings);

        container = findContainer();

        sScreenSize = findViewById(R.id.SScreenSize);
        sScreenSize.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, SCREEN_SIZES));
        sFexcorePreset = findViewById(R.id.SFexcorePreset);
        cbSsbs = findViewById(R.id.CBSsbs);
        tvFolderCheck = findViewById(R.id.TVFolderCheck);

        findViewById(R.id.BTBack).setOnClickListener((v) -> finish());
        findViewById(R.id.BTSave).setOnClickListener((v) -> save());
        findViewById(R.id.BTCheckFolder).setOnClickListener((v) -> checkGameFolder());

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
            sFexcorePreset.setEnabled(false);
            cbSsbs.setEnabled(false);
            checkGameFolder();
            return;
        }
        tvContainer.setText("Container: " + container.getName() + "  -  " + container.getEmulator() +
            "\nDXVK " + new KeyValueSet(container.getDXWrapperConfig()).get("version") + " (install an arm64ec DXVK from Contents for native speed)");
        sScreenSize.setSelection(Math.max(0, indexOf(SCREEN_SIZES, container.getScreenSize())));
        FEXCorePresetManager.loadSpinner(sFexcorePreset, container.getFEXCorePreset());
        cbSsbs.setChecked(container.isForceSsbs());
        checkGameFolder();
    }

    private static int indexOf(String[] values, String value) {
        for (int i = 0; i < values.length; i++) if (values[i].equals(value)) return i;
        return -1;
    }

    private void save() {
        if (container != null) {
            try {
                container.setScreenSize(SCREEN_SIZES[sScreenSize.getSelectedItemPosition()]);
                container.setFEXCorePreset(FEXCorePresetManager.getSpinnerSelectedId(sFexcorePreset));
                container.setForceSsbs(cbSsbs.isChecked());
                container.saveData();
                AppUtils.showToast(this, "Saved. Restart the game to apply.");
            }
            catch (Exception e) {
                AppUtils.showToast(this, "Could not save: " + e.getMessage());
            }
        }
        finish();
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
