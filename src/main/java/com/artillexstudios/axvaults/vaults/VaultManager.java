package com.artillexstudios.axvaults.vaults;

import com.artillexstudios.axvaults.AxVaults;
import com.artillexstudios.axvaults.utils.ThreadUtils;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.inventory.Inventory;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

public class VaultManager {
    private static final ConcurrentHashMap<UUID, VaultPlayer> players = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<UUID, CompletableFuture<VaultPlayer>> loadingPlayers = new ConcurrentHashMap<>();

    public static ConcurrentHashMap<UUID, VaultPlayer> getPlayers() {
        return players;
    }

    @ApiStatus.Internal
    public static ConcurrentHashMap<UUID, CompletableFuture<VaultPlayer>> getLoadingPlayers() {
        return loadingPlayers;
    }

    public static void loadPlayer(@NotNull OfflinePlayer offlinePlayer) {
        if (players.containsKey(offlinePlayer.getUniqueId())) return;

        VaultPlayer vaultPlayer = new VaultPlayer(offlinePlayer.getUniqueId());
        AxVaults.getThreadedQueue().submit(vaultPlayer::load);
    }

    // the future is always completed from the main thread
    public static CompletableFuture<VaultPlayer> getPlayer(@NotNull OfflinePlayer offlinePlayer) {
        CompletableFuture<VaultPlayer> loading = loadingPlayers.get(offlinePlayer.getUniqueId());
        if (loading != null) return loading;

        CompletableFuture<VaultPlayer> cf = new CompletableFuture<>();

        VaultPlayer vaultPlayer = players.compute(offlinePlayer.getUniqueId(), (uuid, current) -> {
            if (current == null) return new VaultPlayer(uuid);
            current.updateLastAccess();
            return current;
        });
        if (vaultPlayer.isLoaded()) {
            ThreadUtils.runSync(() -> {
                cf.complete(vaultPlayer);
            });
            return cf;
        }

        loadingPlayers.put(offlinePlayer.getUniqueId(), cf);
        AxVaults.getThreadedQueue().submit(() -> {
            vaultPlayer.load(cf);
        });
        cf.thenRun(() -> {
            loadingPlayers.remove(offlinePlayer.getUniqueId());
        });
        return cf;
    }

    @Nullable
    public static VaultPlayer getPlayerOrNull(@NotNull OfflinePlayer offlinePlayer) {
        return players.get(offlinePlayer.getUniqueId());
    }

    public static void cleanup(VaultPlayer vaultPlayer) {
        if (!vaultPlayer.getVaultMap().isEmpty()) return;
        if (Bukkit.getPlayer(vaultPlayer.getUUID()) != null) return;
        players.remove(vaultPlayer.getUUID());
        loadingPlayers.remove(vaultPlayer.getUUID());
    }

    public static void unloadIfUnused(@NotNull UUID uuid) {
        players.computeIfPresent(uuid, (key, vaultPlayer) -> isUnused(vaultPlayer) ? null : vaultPlayer);
    }

    private static boolean isUnused(VaultPlayer vaultPlayer) {
        if (!vaultPlayer.isLoaded() || loadingPlayers.containsKey(vaultPlayer.getUUID())) return false;
        if (Bukkit.getPlayer(vaultPlayer.getUUID()) != null) return false;
        // getPlayer hands out the player a few ticks before a vault is opened, so wait 5 seconds after the last access
        if (System.currentTimeMillis() - vaultPlayer.getLastAccess() <= 5_000L) return false;
        for (Vault vault : vaultPlayer.getVaultMap().values()) {
            if (vault.isOpened() || vault.hasChanged().get()) return false;
        }
        return true;
    }

    public static List<Vault> getVaults() {
        ArrayList<Vault> vaults = new ArrayList<>();
        for (VaultPlayer vaultPlayer : players.values()) {
            vaults.addAll(vaultPlayer.getVaultMap().values());
        }
        return Collections.unmodifiableList(vaults);
    }

    @Nullable
    public static Vault getVault(Inventory inventory) {
        for (VaultPlayer vaultPlayer : players.values()) {
            for (Vault vault : vaultPlayer.getVaultMap().values()) {
                if (inventory.equals(vault.getStorage())) return vault;
            }
        }
        return null;
    }

    public static boolean removeVault(@NotNull Vault vault) {
        VaultPlayer vaultPlayer = vault.getVaultPlayer();
        boolean success = vaultPlayer.removeVault(vault) != null;
        if (success) cleanup(vaultPlayer);
        return success;
    }
}
