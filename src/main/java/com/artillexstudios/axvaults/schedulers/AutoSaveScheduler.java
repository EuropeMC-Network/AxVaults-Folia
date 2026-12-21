package com.artillexstudios.axvaults.schedulers;

import com.artillexstudios.axapi.executor.ExceptionReportingScheduledThreadPool;
import com.artillexstudios.axapi.utils.mutable.MutableInteger;
import com.artillexstudios.axvaults.utils.VaultUtils;
import com.artillexstudios.axvaults.vaults.Vault;
import com.artillexstudios.axvaults.vaults.VaultManager;
import com.artillexstudios.axvaults.vaults.VaultPlayer;
import org.jetbrains.annotations.ApiStatus;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static com.artillexstudios.axvaults.AxVaults.CONFIG;

public class AutoSaveScheduler {
    private static ExceptionReportingScheduledThreadPool pool = null;
    private static long lastSave = -1;
    private static long savedVaults = -1;
    private static final Runnable saveRunnable = () -> {
        long saveStart = System.currentTimeMillis();
        MutableInteger saved = new MutableInteger();

        List<CompletableFuture<Void>> futures = new ArrayList<>();
        try {
            for (VaultPlayer vaultPlayer : VaultManager.getPlayers().values()) {
                List<CompletableFuture<Void>> playerFutures = new ArrayList<>();
                for (Vault vault : vaultPlayer.getVaultMap().values()) {
                    if (vault.hasChanged().get()) { // only save if the vault has been touched since the last save
                        playerFutures.add(VaultUtils.save(vault));
                        saved.increment();
                    }
                    if (vault.isOpened()) continue;
                    vault.hasChanged().set(false); // if the player is not currently editing it, set changed to false
                }
                futures.addAll(playerFutures);
                // only unload after the saves are done, otherwise the next load could read old data
                CompletableFuture.allOf(playerFutures.toArray(CompletableFuture[]::new)).thenRun(() -> {
                    VaultManager.unloadIfUnused(vaultPlayer.getUUID());
                });
            }
        } catch (Exception ex) {
            ex.printStackTrace();
        }

        CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).thenRun(() -> {
            lastSave = System.currentTimeMillis() - saveStart;
            savedVaults = saved.get();
        });
    };

    public static void start() {
        int autoSaveMinutes = CONFIG.getInt("auto-save-minutes");
        if (pool != null) pool.shutdown();

        pool = new ExceptionReportingScheduledThreadPool(1);
        pool.scheduleAtFixedRate(saveRunnable, autoSaveMinutes, autoSaveMinutes, TimeUnit.MINUTES);
    }

    public static void stop() {
        if (pool == null) return;
        pool.shutdown();
    }

    public static long getLastSaveLength() {
        return lastSave;
    }

    public static long getSavedVaults() {
        return savedVaults;
    }

    @ApiStatus.Internal
    public static Runnable getSaveRunnable() {
        return saveRunnable;
    }
}
