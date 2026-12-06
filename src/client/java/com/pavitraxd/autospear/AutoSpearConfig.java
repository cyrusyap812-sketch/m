package com.pavitraxd.autospear;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;

public final class AutoSpearConfig {
    private static final String FILE_NAME = "autospear.properties";
    public static final int MIN_DELAY_TICKS = 0;
    public static final int MAX_DELAY_TICKS = 15;

    private final Path path;
    private boolean enabled;
    private int toggleKeyCode;
    private int swapBackDelayTicks;

    private AutoSpearConfig(Path path, boolean enabled, int toggleKeyCode, int swapBackDelayTicks) {
        this.path = path;
        this.enabled = enabled;
        this.toggleKeyCode = toggleKeyCode;
        this.swapBackDelayTicks = swapBackDelayTicks;
    }

    public static AutoSpearConfig load() {
        Path path = FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
        Properties props = new Properties();
        if (Files.isRegularFile(path)) {
            try (InputStream in = Files.newInputStream(path)) {
                props.load(in);
            } catch (IOException ignored) {}
        }
        int toggleKey;
        int swapBackDelay;
        try {
            toggleKey = Integer.parseInt(props.getProperty("toggle_key", "79"));
        } catch (NumberFormatException e) {
            toggleKey = 79;
        }
        try {
            swapBackDelay = Integer.parseInt(props.getProperty("swap_back_delay", "3"));
            swapBackDelay = Math.max(MIN_DELAY_TICKS, Math.min(MAX_DELAY_TICKS, swapBackDelay));
        } catch (NumberFormatException e) {
            swapBackDelay = 3;
        }
        AutoSpearConfig config = new AutoSpearConfig(
                path,
                Boolean.parseBoolean(props.getProperty("enabled", "true")),
                toggleKey,
                swapBackDelay
        );
        config.save();
        return config;
    }

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    public int getToggleKeyCode() { return toggleKeyCode; }
    public void setToggleKeyCode(int toggleKeyCode) { this.toggleKeyCode = toggleKeyCode; }

    public int getSwapBackDelayTicks() { return swapBackDelayTicks; }
    public void setSwapBackDelayTicks(int ticks) { this.swapBackDelayTicks = Math.max(MIN_DELAY_TICKS, Math.min(MAX_DELAY_TICKS, ticks)); }

    public void save() {
        Properties props = new Properties();
        props.setProperty("enabled", Boolean.toString(enabled));
        props.setProperty("toggle_key", Integer.toString(toggleKeyCode));
        props.setProperty("swap_back_delay", Integer.toString(swapBackDelayTicks));
        try {
            Files.createDirectories(path.getParent());
            try (OutputStream out = Files.newOutputStream(path)) {
                props.store(out, "AutoSpear");
            }
        } catch (IOException ignored) {}
    }
}
