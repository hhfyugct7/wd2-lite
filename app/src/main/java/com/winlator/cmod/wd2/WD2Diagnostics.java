package com.winlator.cmod.wd2;

import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.util.Log;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.ContainerManager;
import com.winlator.cmod.contents.ContentProfile;
import com.winlator.cmod.contents.ContentsManager;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.StringUtils;
import com.winlator.cmod.xenvironment.ImageFs;
import com.winlator.cmod.xenvironment.ImageFsInstaller;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.text.DateFormat;
import java.util.Arrays;
import java.util.Date;

/**
 * Writes a plain-text report about the state of the WD2 setup. Everything a
 * failed launch can be diagnosed from is in one file: the container settings,
 * the generated shortcut, the DLLs FEXCore and DXVK have to put in place, and
 * the tail of the launch log.
 *
 * It only reads state; it never changes the container.
 */
public abstract class WD2Diagnostics {
    private static final String TAG = "WD2Diagnostics";

    /** Collects the report and writes it to the given file. Returns true on success. */
    public static boolean write(Context context, File output) {
        try {
            File parent = output.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) return false;

            StringBuilder text = new StringBuilder();
            text.append("Watch Dogs 2 wrapper diagnostics\n");
            text.append("Written: ").append(DateFormat.getDateTimeInstance().format(new Date())).append('\n');

            section(text, "App");
            try {
                PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
                text.append("package: ").append(info.packageName).append('\n');
                text.append("version: ").append(info.versionName).append(" (").append(info.versionCode).append(")\n");
            }
            catch (Exception e) {
                text.append("version: unavailable (").append(e).append(")\n");
            }

            section(text, "Device");
            text.append("model: ").append(Build.MODEL).append(" / ").append(Build.DEVICE).append('\n');
            text.append("android: ").append(Build.VERSION.RELEASE).append(" (api ").append(Build.VERSION.SDK_INT).append(")\n");
            text.append("soc: ").append(Build.SOC_MANUFACTURER).append(" / ").append(Build.SOC_MODEL).append('\n');
            text.append("cores: ").append(Runtime.getRuntime().availableProcessors()).append('\n');
            text.append("big cores (auto): ").append(WD2Profile.bigCores()).append('\n');
            text.append("cpu capacities: ").append(cpuCapacities()).append('\n');
            try {
                ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
                ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(memory);
                text.append("ram: ").append(memory.totalMem / (1024 * 1024)).append(" MB total, ")
                        .append(memory.availMem / (1024 * 1024)).append(" MB free\n");
            }
            catch (Exception ignored) {
            }
            text.append("game exe: ").append(describe(new File(WD2Profile.GAME_DIR, WD2Profile.GAME_EXE))).append('\n');
            text.append("game data: ").append(describe(new File(WD2Profile.GAME_DIR, "data_win64"))).append('\n');

            section(text, "Image filesystem");
            ImageFs imageFs = ImageFs.find(context);
            text.append("root: ").append(imageFs.getRootDir()).append('\n');
            text.append("valid: ").append(imageFs.isValid()).append("  version: ").append(imageFs.getVersion())
                    .append("  required: ").append(ImageFsInstaller.LATEST_VERSION).append('\n');
            text.append("proton: ").append(describe(new File(imageFs.getRootDir(), "opt/" + WD2Profile.MAIN_WINE))).append('\n');
            text.append("prefixPack: ").append(describe(new File(imageFs.getRootDir(),
                    "opt/" + WD2Profile.MAIN_WINE + "/prefixPack.txz"))).append('\n');
            File wine = new File(imageFs.getRootDir(), "opt/" + WD2Profile.MAIN_WINE + "/bin/wine");
            text.append("wine binary: ").append(describe(wine)).append('\n');
            text.append("active home link: ").append(describe(new File(imageFs.getRootDir(), "home/" + ImageFs.USER))).append('\n');

            section(text, "FEXCore runtime (the translator must be in both places)");
            File system32 = new File(imageFs.getRootDir(), ImageFs.WINEPREFIX + "/drive_c/windows/system32");
            File unix = new File(imageFs.getRootDir(), "usr/lib/wine/aarch64-unix");
            for (String name : new String[]{"libarm64ecfex.dll", "libwow64fex.dll"})
                text.append(name).append(": ").append(describe(new File(system32, name))).append('\n');
            for (String name : new String[]{"libarm64ecfex.so", "libwow64fex.so"})
                text.append(name).append(": ").append(describe(new File(unix, name))).append('\n');
            text.append("winhandler.exe: ").append(describe(new File(system32.getParentFile(), "winhandler.exe"))).append('\n');

            section(text, "DXVK content");
            ContentsManager contents = new ContentsManager(context);
            contents.syncContents();
            for (ContentProfile profile : contents.getInstalledProfiles(ContentProfile.ContentType.CONTENT_TYPE_DXVK)) {
                text.append("installed: ").append(profile.verName).append(" (verCode ").append(profile.verCode).append(")\n");
                text.append("  dir: ").append(ContentsManager.getInstallDir(context, profile)).append('\n');
                text.append("  applied: ").append(contents.isContentApplied(profile)).append('\n');
            }
            for (String name : new String[]{"d3d11.dll", "dxgi.dll", "d3d10core.dll", "d3d9.dll"}) {
                File dll = new File(system32, name);
                text.append("system32/").append(name).append(": ").append(describe(dll)).append('\n');
            }

            Container container = null;
            for (Container candidate : new ContainerManager(context).getContainers()) {
                if (candidate.getName().equals(WD2Profile.CONTAINER_NAME)) {
                    container = candidate;
                    break;
                }
            }

            section(text, "Container");
            if (container == null) {
                text.append("none created yet\n");
            }
            else {
                text.append("id: ").append(container.id).append("  root: ").append(container.getRootDir()).append('\n');
                text.append("wine: ").append(container.getWineVersion()).append('\n');
                text.append("emulator: ").append(container.getEmulator())
                        .append("  fexcore: ").append(container.getFEXCoreVersion())
                        .append("  preset: ").append(container.getFEXCorePreset()).append('\n');
                text.append("fexcoreBundledRevision: ").append(container.getExtra("fexcoreBundledRevision")).append('\n');
                text.append("screen: ").append(container.getScreenSize()).append('\n');
                text.append("graphicsDriver: ").append(container.getGraphicsDriver()).append('\n');
                text.append("graphicsDriverConfig: ").append(container.getGraphicsDriverConfig()).append('\n');
                text.append("dxwrapper: ").append(container.getDXWrapper()).append('\n');
                text.append("dxwrapperConfig: ").append(container.getDXWrapperConfig()).append('\n');
                text.append("cpuList: ").append(container.getCPUList()).append('\n');
                text.append("cpuListWoW64: ").append(container.getCPUListWoW64()).append('\n');
                text.append("envVars: ").append(container.getEnvVars()).append('\n');
                text.append("prefix ready: ").append(new File(container.getRootDir(), ".wine/user.reg").isFile()).append('\n');
                text.append("dosdevices: ").append(Arrays.toString(
                        new File(container.getRootDir(), ".wine/dosdevices").list())).append('\n');
                text.append("gamer profile: ").append(describe(WD2Profile.gamerProfileFile(container))).append('\n');

                section(text, "Shortcut");
                File shortcut = new File(container.getDesktopDir(), WD2Profile.SHORTCUT_NAME);
                text.append("path: ").append(shortcut).append('\n');
                text.append("exists: ").append(shortcut.isFile()).append('\n');
                if (shortcut.isFile()) text.append(FileUtils.readString(shortcut)).append('\n');

                section(text, "Launch command that Ludashi builds");
                File exe = new File(WD2Profile.GAME_DIR, WD2Profile.GAME_EXE);
                text.append("WINEPREFIX: ").append(imageFs.wineprefix).append('\n');
                text.append("wine explorer /desktop=shell,<screen> winhandler.exe /dir ")
                        .append(StringUtils.escapeDOSPath(exe.getParent()))
                        .append(" \"").append(exe.getName()).append("\"\n");
                text.append("folder exists on the phone: ").append(exe.getParentFile().isDirectory()).append('\n');
            }

            section(text, "Last launch log");
            File log = newestLog(context);
            if (log == null) {
                text.append("no log file (logs are written when the game runs)\n");
            }
            else {
                text.append("file: ").append(log).append('\n');
                text.append(tail(log, 200));
            }

            try (PrintWriter writer = new PrintWriter(new FileWriter(output))) {
                writer.print(text);
            }
            return true;
        }
        catch (Exception e) {
            Log.e(TAG, "Unable to write diagnostics", e);
            return false;
        }
    }

    private static void section(StringBuilder text, String title) {
        text.append("\n--- ").append(title).append(" ---\n");
    }

    private static String describe(File file) {
        if (!file.exists()) return "MISSING (" + file + ")";
        return file + " (" + (file.isDirectory() ? "directory" : file.length() + " bytes") + ")";
    }

    private static String cpuCapacities() {
        StringBuilder list = new StringBuilder();
        for (int i = 0; i < Runtime.getRuntime().availableProcessors(); i++) {
            if (list.length() > 0) list.append(' ');
            list.append(i).append('=');
            File file = new File("/sys/devices/system/cpu/cpu" + i + "/cpu_capacity");
            try {
                list.append(file.canRead() ? FileUtils.readString(file).trim() : "?");
            }
            catch (Exception e) {
                list.append("?");
            }
        }
        return list.toString();
    }

    /** The newest logcat capture written by Ludashi's own logger, if any. */
    private static File newestLog(Context context) {
        File[] roots = {new File("/storage/emulated/0/Winlator/logs")};
        File best = null;
        for (File root : roots) {
            File[] files = root.listFiles((dir, name) -> name.endsWith(".txt"));
            if (files == null) continue;
            for (File file : files) if (best == null || file.lastModified() > best.lastModified()) best = file;
        }
        return best;
    }

    private static String tail(File file, int lines) {
        try {
            String[] all = FileUtils.readString(file).split("\n");
            StringBuilder text = new StringBuilder();
            int start = Math.max(0, all.length - lines);
            for (int i = start; i < all.length; i++) text.append(all[i]).append('\n');
            return text.toString();
        }
        catch (Exception e) {
            return "unreadable: " + e;
        }
    }
}
