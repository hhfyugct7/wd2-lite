package com.winlator.wd2;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.winlator.R;
import com.winlator.XServerDisplayActivity;
import com.winlator.container.Container;
import com.winlator.container.ContainerManager;
import com.winlator.container.GraphicsDrivers;
import com.winlator.core.FileUtils;
import com.winlator.core.StringUtils;
import com.winlator.xenvironment.RootFS;
import com.winlator.xenvironment.RootFSInstaller;

import java.io.File;

/**
 * The only screen this fork shows. It either launches Watch Dogs 2 or asks for
 * the one thing it needs (the game folder) and then launches it.
 */
public class WD2Launcher extends AppCompatActivity {
    private static final int PICK_FOLDER_REQUEST_CODE = 1001;
    private static final int PERMISSION_REQUEST_CODE = 1000;

    private TextView tvStatus;
    private ProgressBar progressBar;
    private Button btLaunch;
    private Button btSettings;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_wd2_launcher);

        tvStatus = findViewById(R.id.TVStatus);
        progressBar = findViewById(R.id.ProgressBar);
        btLaunch = findViewById(R.id.BTLaunch);
        btSettings = findViewById(R.id.BTSettings);

        btLaunch.setOnClickListener((view) -> launch());
        btSettings.setOnClickListener((view) -> startActivity(new Intent(this, WD2SettingsActivity.class)));

        if (requestStoragePermission()) {
            setStatus("Grant storage access to load the game", true);
            return;
        }
        RootFSInstaller.installIfNeeded(this);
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
        if (requestCode == PERMISSION_REQUEST_CODE) {
            if (hasStoragePermission()) {
                RootFSInstaller.installIfNeeded(this);
                refreshState();
            }
            else setStatus("Storage access is required. Open the settings to grant it.", false);
        }
    }

    private void refreshState() {
        RootFS rootFS = RootFS.find(this);
        if (!rootFS.isValid() || rootFS.getVersion() < RootFSInstaller.LATEST_VERSION) {
            setStatus("Installing the translation layer. Keep this screen open", true);
            return;
        }
        Container container = findContainer();
        if (container != null && isWinePrefixReady(container)) setStatus("Ready. Watch Dogs 2 is set to run at 720p / 30 fps", false);
        else if (container != null) setStatus("First start sets up the Windows prefix. It takes a few minutes", false);
        else setStatus("Game files found. Tap launch to set everything up", false);
    }

    private void setStatus(String text, boolean busy) {
        tvStatus.setText(text);
        progressBar.setVisibility(busy ? View.VISIBLE : View.GONE);
        btLaunch.setEnabled(!busy);
        btSettings.setEnabled(!busy);
    }

    private static boolean isWinePrefixReady(Container container) {
        File userReg = new File(container.getRootDir(), ".wine/user.reg");
        return userReg.isFile() && userReg.length() > 0;
    }

    private Container findContainer() {
        for (Container container : new ContainerManager(this).getContainers()) {
            if (container.getName().equals(WD2Profile.CONTAINER_NAME)) return container;
        }
        return null;
    }

    private void launch() {
        if (!hasStoragePermission()) {
            requestStoragePermission();
            return;
        }

        File gameExe = new File(WD2Profile.DEFAULT_GAME_DIR, WD2Profile.GAME_EXE.replace("\\", "/"));
        if (!gameExe.isFile()) {
            setStatus("bin/WatchDogs2.exe was not found in "+WD2Profile.DEFAULT_GAME_DIR, false);
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), PICK_FOLDER_REQUEST_CODE);
            return;
        }

        Container container = findContainer();
        if (container != null) {
            startGame(container);
            return;
        }

        setStatus("Setting up the container", true);
        new ContainerManager(this).createContainerAsync(WD2Profile.containerData(), (created) -> {
            if (created == null) {
                setStatus("Could not create the container", false);
                return;
            }
            startGame(created);
        });
    }

    private void startGame(Container container) {
        File shortcutFile = new File(container.getUserDir(), "Desktop/Watch Dogs 2.desktop");
        try {
            WD2Profile.registerBox64Preset(this);
            WD2Profile.ensureBox64RC(this, new File(RootFS.find(this).getRootDir(), "/etc/config.box64rc"));
            writeShortcut(container, shortcutFile);
        }
        catch (Exception e) {
            setStatus("Could not prepare the shortcut: "+e.getMessage(), false);
            return;
        }

        setStatus("Starting", true);
        Intent intent = new Intent(this, XServerDisplayActivity.class);
        intent.putExtra("container_id", container.id);
        intent.putExtra("shortcut_path", shortcutFile.getPath());
        startActivity(intent);
    }

    /**
     * Same desktop-entry format the app's own Shortcuts screen writes. The
     * Exec line is the game exe plus its binary directory ("/dir"), which is
     * what winhandler.exe needs to launch the game in its own working folder.
     */
    private void writeShortcut(Container container, File file) throws Exception {
        File desktopDir = file.getParentFile();
        if (!desktopDir.isDirectory() && !desktopDir.mkdirs()) throw new java.io.IOException("Cannot create "+desktopDir);

        String execPath = WD2Profile.DEFAULT_GAME_DIR + "/" + WD2Profile.GAME_EXE.replace("\\", "/");
        String execDir = execPath.substring(0, execPath.lastIndexOf('/'));
        String filename = execPath.substring(execPath.lastIndexOf('/') + 1);

        String content = "[Desktop Entry]\n" +
            "Name=Watch Dogs 2\n" +
            "Exec=wine start /dir "+StringUtils.escapeDOSPath(execDir)+" \""+filename+"\"\n" +
            "Icon=steam_icon_447040\n" +
            "Type=Application\n" +
            "\n[Extra Data]\n" +
            "graphicsDriver="+GraphicsDrivers.TURNIP+","+GraphicsDrivers.DEFAULT_OPENGL_DRIVER+"\n" +
            "dxwrapperConfig="+WD2Profile.dxvkConfig()+"\n" +
            "envVars="+WD2Profile.envVars()+"\n" +
            "box64Preset="+WD2Profile.BOX64_PRESET+"\n" +
            "screenSize="+WD2Profile.SCREEN_SIZE+"\n";
        FileUtils.writeString(file, content);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_FOLDER_REQUEST_CODE || resultCode != RESULT_OK || data == null || data.getData() == null) return;

        Uri uri = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }
        catch (SecurityException e) {}

        File gameExe = new File(WD2Profile.DEFAULT_GAME_DIR, WD2Profile.GAME_EXE.replace("\\", "/"));
        if (gameExe.isFile()) setStatus("Game files found. Tap launch", false);
        else setStatus("That is not the game folder (bin/"+WD2Profile.GAME_EXE.replace("\\", "/")+" is missing)", false);
    }
}
