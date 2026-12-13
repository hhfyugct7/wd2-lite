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
    private boolean busy;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_wd2_launcher);

        tvStatus = findViewById(R.id.TVStatus);
        progressBar = findViewById(R.id.ProgressBar);
        btLaunch = findViewById(R.id.BTLaunch);
        btSettings = findViewById(R.id.BTSettings);
        btOpenApp = findViewById(R.id.BTOpenApp);

        btLaunch.setOnClickListener((v) -> launch());
        btSettings.setOnClickListener((v) -> startActivity(new Intent(this, WD2SettingsActivity.class)));
        btOpenApp.setOnClickListener((v) -> openFullApp());

        if (requestStoragePermission()) return;
        refreshState();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (hasStoragePermission()) refreshState();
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
        if (prefixReady) setStatus("Ready. FEXCore + Proton 11 (arm64ec), 720p, 30 fps cap", false);
        else if (container != null) setStatus("First start builds the Windows prefix. This takes a few minutes", false);
        else setStatus("Game files found. Tap launch to set everything up", false);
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
    }

    private Container findContainer() {
        for (Container container : new ContainerManager(this).getContainers()) {
            if (container.getName().equals(WD2Profile.CONTAINER_NAME)) return container;
        }
        return null;
    }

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

        ContentsManager contentsManager = new ContentsManager(this);
        if (!WD2Profile.isArm64EcDxvkInstalled(contentsManager)) {
            // DXVK must be the arm64ec build before the prefix is populated, else
            // the x86_64 DXVK from the APK is the one the container gets.
            setStatus("Installing the arm64ec DXVK build (once, ~8 MB)", true);
            WD2Profile.installArm64EcDxvk(contentsManager, getCacheDir(), (error) -> runOnUiThread(() -> {
                if (error != null) {
                    setStatus("DXVK install failed: " + error, false);
                    return;
                }
                continueLaunch();
            }));
            return;
        }
        continueLaunch();
    }

    private void continueLaunch() {
        Container container = findContainer();
        if (container != null) {
            startGame(container);
            return;
        }

        setStatus("Creating the Watch Dogs 2 container", true);
        new ContainerManager(this).createContainerAsync(WD2Profile.containerData(), new ContentsManager(this), (created) -> {
            if (created == null) {
                setStatus("Could not create the container. Check free storage", false);
                return;
            }
            startGame(created);
        });
    }

    private void startGame(Container container) {
        try {
            WD2Profile.writeShortcut(container);
        }
        catch (Exception e) {
            setStatus("Could not prepare the shortcut: " + e.getMessage(), false);
            return;
        }

        setStatus("Starting", true);
        File shortcut = new File(container.getDesktopDir(), WD2Profile.SHORTCUT_NAME);
        Intent intent = new Intent(this, XServerDisplayActivity.class);
        intent.putExtra("container_id", container.id);
        intent.putExtra("shortcut_path", shortcut.getPath());
        startActivity(intent);
        AppUtils.showToast(this, "Watch Dogs 2 is starting");
    }
}
