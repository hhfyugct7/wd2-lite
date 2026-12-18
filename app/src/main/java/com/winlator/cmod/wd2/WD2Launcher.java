package com.winlator.cmod.wd2;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.winlator.cmod.R;
import com.winlator.cmod.XServerDisplayActivity;
import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.ContainerManager;
import com.winlator.cmod.contents.ContentProfile;
import com.winlator.cmod.contents.ContentsManager;
import com.winlator.cmod.core.AppUtils;
import com.winlator.cmod.xenvironment.ImageFs;
import com.winlator.cmod.xenvironment.ImageFsInstaller;

import java.io.File;

/** The only screen this fork shows: launch Watch Dogs 2. */
public class WD2Launcher extends AppCompatActivity {
    private static final int PERMISSION_REQUEST_CODE = 1000;

    private TextView tvStatus;
    private ProgressBar progressBar;
    private Button btLaunch;
    private Button btSettings;
    private Button btOpenApp;
    private Button btDiagnostics;
    private boolean busy;

    private ContentsManager contentsManager;
    private WD2Settings settings;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_wd2_launcher);

        tvStatus = findViewById(R.id.TVStatus);
        progressBar = findViewById(R.id.ProgressBar);
        btLaunch = findViewById(R.id.BTLaunch);
        btSettings = findViewById(R.id.BTSettings);
        btOpenApp = findViewById(R.id.BTOpenApp);
        btDiagnostics = findViewById(R.id.BTDiagnostics);

        contentsManager = new ContentsManager(this);
        settings = WD2Settings.load(this);

        // Ludashi only writes its launch log when this is on. Without it a
        // failed start leaves no trace, so keep it on for this wrapper.
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
                .edit().putBoolean("enable_winlator_logs", true).apply();

        btLaunch.setOnClickListener((v) -> launch());
        btSettings.setOnClickListener((v) -> startActivity(new Intent(this, WD2SettingsActivity.class)));
        btOpenApp.setOnClickListener((v) -> openFullApp());
        btDiagnostics.setOnClickListener((v) -> saveDiagnostics());

        if (requestStoragePermission()) return;
        refreshState();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (hasStoragePermission()) {
            settings = WD2Settings.load(this);
            // The game writes its own settings file while it runs; pick those up
            // so the performance profile is applied from the next launch on.
            Container container = findContainer();
            if (container != null) WD2Profile.applyGamerProfile(container);
            refreshState();
        }
    }

    private boolean hasStoragePermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED &&
               ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean requestStoragePermission() {
        if (hasStoragePermission()) return false;
        ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE}, PERMISSION_REQUEST_CODE);
        return true;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERMISSION_REQUEST_CODE) refreshState();
    }

    private void refreshState() {
        ImageFs imageFs = ImageFs.find(this);
        if (!imageFs.isValid() || imageFs.getVersion() < ImageFsInstaller.LATEST_VERSION) {
            setStatus("Setting up the compatibility files. Keep this screen open", true);
            new Handler().postDelayed(this::installSystemFiles, 300);
            return;
        }
        Container container = findContainer();
        boolean prefixReady = container != null && new File(container.getRootDir(), ".wine/user.reg").isFile();
        String dxvk = settings.dxvkVersion();
        if (prefixReady) {
            String status = "Ready. FEXCore + Proton 11 (arm64ec) · DXVK " + dxvk + " · " +
                    settings.screenSize + " · " + settings.fpsCap + " fps · " + settings.graphicsDriver;
            if (WD2Profile.gamerProfileFile(container).isFile()) status += " · profile applied";
            setStatus(status, false);
        }
        else if (container != null) {
            setStatus("First start builds the Windows prefix. This takes a few minutes", false);
        }
        else {
            setStatus("Game files found. Tap launch to set everything up", false);
        }
    }

    /** The complete Ludashi UI: shortcuts, per-game settings, contents, file manager, settings. */
    private void openFullApp() {
        startActivity(new Intent(this, com.winlator.cmod.MainActivity.class));
    }

    /** Delegates to the app's own installer, which shows progress and reports when done. */
    private void installSystemFiles() {
        openFullApp();
    }

    private void setStatus(String text, boolean isBusy) {
        busy = isBusy;
        tvStatus.setText(text);
        progressBar.setVisibility(isBusy ? View.VISIBLE : View.GONE);
        btLaunch.setEnabled(!isBusy);
        btSettings.setEnabled(!isBusy);
        btOpenApp.setEnabled(!isBusy);
        btDiagnostics.setEnabled(!isBusy);
    }

    /** One file with everything needed to tell why the game did not start. */
    private void saveDiagnostics() {
        File output = new File(android.os.Environment.getExternalStoragePublicDirectory(
                android.os.Environment.DIRECTORY_DOWNLOADS), "wd2-diagnostics.txt");
        boolean written = WD2Diagnostics.write(this, output);
        AppUtils.showToast(this, written ? "Saved to " + output.getPath() : "Could not write " + output.getPath());
    }

    private Container findContainer() {
        for (Container container : new ContainerManager(this).getContainers()) {
            if (container.getName().equals(WD2Profile.CONTAINER_NAME)) return container;
        }
        return null;
    }

    // --------------------------------------------------------------- launch

    private void launch() {
        if (busy) return;
        if (!hasStoragePermission()) {
            requestStoragePermission();
            return;
        }

        File exe = new File(WD2Profile.GAME_DIR, WD2Profile.GAME_EXE);
        if (!exe.isFile()) {
            setStatus("Not found: " + exe.getPath() + "  (put the game files there)", false);
            return;
        }

        ImageFs imageFs = ImageFs.find(this);
        if (!imageFs.isValid() || imageFs.getVersion() < ImageFsInstaller.LATEST_VERSION) {
            refreshState();
            return;
        }

        ensureDxvk();
    }

    /** Makes sure the selected DXVK build is installed, then continues the launch. */
    private void ensureDxvk() {
        WD2Profile.DxvkBuild build = settings.dxvkContent();
        if (build == null) {
            // Bundled DXVK: nothing to install.
            continueLaunch();
            return;
        }

        if (WD2Profile.installedDxvkVersion(contentsManager, build.expectedVersion) != null) {
            continueLaunch();
            return;
        }

        setStatus("Installing " + build.label + " (once, ~6 MB)", true);
        WD2Profile.installDxvk(contentsManager, getCacheDir(), build,
                (ContentProfile profile) -> runOnUiThread(() -> continueLaunch()),
                (String error) -> runOnUiThread(() -> {
                    setStatus("DXVK install failed (" + error + "). Using the bundled DXVK", false);
                    // Fall back to the bundled build so the game still starts.
                    settings.dxvkBuild = -1;
                    settings.save(this);
                    continueLaunch();
                }));
    }

    private void continueLaunch() {
        Container container = findContainer();
        if (container != null) {
            applyProfile(container);
            startGame(container);
            return;
        }

        setStatus("Creating the Watch Dogs 2 container", true);
        new ContainerManager(this).createContainerAsync(settings.containerData(), contentsManager, (created) -> {
            if (created == null) {
                setStatus("Could not create the container. Check free storage", false);
                return;
            }
            applyProfile(created);
            startGame(created);
        });
    }

    /** Keeps the container and the shortcut in sync with the chosen profile. */
    private void applyProfile(Container container) {
        try {
            settings.applyTo(container);
            container.saveData();
        }
        catch (Exception e) {
            android.util.Log.w("WD2Launcher", "Unable to apply the WD2 profile", e);
        }
    }

    private void startGame(Container container) {
        try {
            WD2Profile.writeShortcut(this, container);
        }
        catch (Exception e) {
            setStatus("Could not prepare the shortcut: " + e.getMessage(), false);
            return;
        }

        // The game's own settings file is patched whenever it exists, so the
        // expensive effects stay off from the second launch onwards.
        boolean profiled = WD2Profile.applyGamerProfile(container);

        setStatus(profiled ? "Starting with the performance profile applied" : "Starting", true);
        File shortcut = new File(container.getDesktopDir(), WD2Profile.SHORTCUT_NAME);
        Intent intent = new Intent(this, XServerDisplayActivity.class);
        intent.putExtra("container_id", container.id);
        intent.putExtra("shortcut_path", shortcut.getPath());
        startActivity(intent);
        AppUtils.showToast(this, "Watch Dogs 2 is starting");
    }
}
