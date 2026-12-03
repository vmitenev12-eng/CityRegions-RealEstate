package com.cityregions.realestate.economy;

import com.cityregions.realestate.region.RegionData;
import com.mojang.authlib.GameProfile;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraftforge.fml.ModList;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public final class EconomyService {
    private static final String PTM2_MOD_ID = "ptm2";
    private static final System.Logger LOGGER = System.getLogger(EconomyService.class.getName());
    private static volatile Ptm2Access ptm2Access;

    private EconomyService() {
    }

    public static boolean usesPtm2() {
        return ModList.get().isLoaded(PTM2_MOD_ID);
    }

    public static Optional<Long> balanceCents(ServerLevel level, UUID player) {
        if (!usesPtm2()) {
            return Optional.of(RegionData.get(level).fallbackBalanceCents(player));
        }
        try {
            Ptm2Access access = ptm2Access();
            Ptm2Account account = access.account(level, player);
            return account == null ? Optional.empty() : Optional.of(toCents(account.balance()));
        } catch (ReflectiveOperationException exception) {
            logPtm2Failure("Could not read a saved PTM2 account", exception);
            return Optional.empty();
        }
    }

    public static boolean applyDeltas(ServerLevel level, Map<UUID, Long> changes) {
        Map<UUID, Long> deltas = combine(changes);
        if (deltas.isEmpty()) {
            return true;
        }
        if (!usesPtm2()) {
            return applyFallbackDeltas(RegionData.get(level), deltas);
        }
        try {
            Ptm2Access access = ptm2Access();
            return access.applyDeltas(level, deltas);
        } catch (ReflectiveOperationException exception) {
            logPtm2Failure("PTM2 balance update failed; prior balances were restored where possible", exception);
            return false;
        }
    }

    public static boolean hasPtm2Account(ServerLevel level, UUID player) {
        if (!usesPtm2()) {
            return true;
        }
        try {
            return ptm2Access().account(level, player) != null;
        } catch (ReflectiveOperationException exception) {
            logPtm2Failure("Could not locate a saved PTM2 account", exception);
            return false;
        }
    }

    private static Map<UUID, Long> combine(Map<UUID, Long> changes) {
        Map<UUID, Long> combined = new HashMap<>();
        changes.forEach((player, delta) -> combined.merge(player, delta, Math::addExact));
        combined.values().removeIf(delta -> delta == 0);
        return combined;
    }

    private static boolean applyFallbackDeltas(RegionData data, Map<UUID, Long> deltas) {
        Map<UUID, Long> resultingBalances = new HashMap<>();
        for (Map.Entry<UUID, Long> entry : deltas.entrySet()) {
            long balance = data.fallbackBalanceCents(entry.getKey());
            long updated;
            try {
                updated = Math.addExact(balance, entry.getValue());
            } catch (ArithmeticException exception) {
                return false;
            }
            if (updated < 0 || updated > 9_000_000_000_000_000L) {
                return false;
            }
            resultingBalances.put(entry.getKey(), updated);
        }
        resultingBalances.forEach(data::setFallbackBalanceCents);
        return true;
    }

    private static long toCents(double balance) {
        if (!Double.isFinite(balance) || balance <= 0) {
            return 0;
        }
        if (balance >= 90_000_000_000_000.0) {
            return 9_000_000_000_000_000L;
        }
        return Math.round(balance * 100.0);
    }

    private static Ptm2Access ptm2Access() throws ReflectiveOperationException {
        Ptm2Access existing = ptm2Access;
        if (existing != null) {
            return existing;
        }
        synchronized (EconomyService.class) {
            if (ptm2Access != null) {
                return ptm2Access;
            }
            ptm2Access = new Ptm2Access();
            return ptm2Access;
        }
    }

    private static void logPtm2Failure(String message, ReflectiveOperationException exception) {
        Throwable cause = exception instanceof InvocationTargetException invocation
                ? invocation.getCause()
                : exception;
        LOGGER.log(System.Logger.Level.ERROR, message + "; rental billing was not applied", cause);
    }

    private static final class Ptm2Access {
        private static final int WORKER_BALANCE_PROPERTY = 2;

        private final Object workerType;
        private final Method getAll;
        private final Method updateValue;
        private final java.lang.reflect.Constructor<?> workerConstructor;
        private final Field workerName;
        private final Field workerBalance;

        private Ptm2Access() throws ReflectiveOperationException {
            ClassLoader loader = EconomyService.class.getClassLoader();
            Class<?> memoryIds = Class.forName(
                    "com.rinventor.ptm2.core.properties.VDMemoryIDs",
                    true,
                    loader
            );
            workerType = memoryIds.getField("WORKER").get(null);
            Class<?> storage = Class.forName(
                    "com.rinventor.ptm2.dimension.virtual.storage.VDStorageHandler",
                    true,
                    loader
            );
            getAll = storage.getMethod("getAll", Level.class, memoryIds);
            updateValue = storage.getMethod(
                    "updateVal",
                    Level.class,
                    memoryIds,
                    int.class,
                    int.class,
                    Object.class
            );
            Class<?> worker = Class.forName(
                    "com.rinventor.ptm2.dimension.virtual.types.VDWorker",
                    true,
                    loader
            );
            workerConstructor = worker.getConstructor(String.class);
            workerName = worker.getField("name");
            workerBalance = worker.getField("money");
        }

        private Ptm2Account account(ServerLevel level, UUID playerId) throws ReflectiveOperationException {
            String name = playerName(level, playerId);
            if (name == null) {
                return null;
            }
            Object result = getAll.invoke(null, level.getServer().overworld(), workerType);
            if (!(result instanceof Map<?, ?> accounts)) {
                throw new IllegalStateException("PTM2 returned an invalid worker account map");
            }
            for (Map.Entry<?, ?> entry : accounts.entrySet()) {
                if (!(entry.getKey() instanceof Integer id) || !(entry.getValue() instanceof String value)) {
                    continue;
                }
                Object worker = workerConstructor.newInstance(value);
                if (name.equals(workerName.get(worker))) {
                    return new Ptm2Account(id, ((Number) workerBalance.get(worker)).doubleValue());
                }
            }
            return null;
        }

        private boolean applyDeltas(ServerLevel level, Map<UUID, Long> deltas)
                throws ReflectiveOperationException {
            Map<Ptm2Account, Long> accountBalances = new HashMap<>();
            for (Map.Entry<UUID, Long> entry : deltas.entrySet()) {
                Ptm2Account account = account(level, entry.getKey());
                if (account == null) {
                    return false;
                }
                long resultingBalance;
                try {
                    resultingBalance = Math.addExact(toCents(account.balance()), entry.getValue());
                } catch (ArithmeticException exception) {
                    return false;
                }
                if (resultingBalance < 0 || resultingBalance > 9_000_000_000_000_000L) {
                    return false;
                }
                accountBalances.put(account, resultingBalance);
            }
            List<Ptm2Account> attemptedUpdates = new ArrayList<>();
            try {
                for (Map.Entry<Ptm2Account, Long> entry : accountBalances.entrySet()) {
                    Ptm2Account account = entry.getKey();
                    attemptedUpdates.add(account);
                    updateValue.invoke(
                            null,
                            level.getServer().overworld(),
                            workerType,
                            account.mapId(),
                            WORKER_BALANCE_PROPERTY,
                            entry.getValue() / 100.0
                    );
                }
            } catch (ReflectiveOperationException exception) {
                for (int i = attemptedUpdates.size() - 1; i >= 0; i--) {
                    Ptm2Account account = attemptedUpdates.get(i);
                    try {
                        updateValue.invoke(
                                null,
                                level.getServer().overworld(),
                                workerType,
                                account.mapId(),
                                WORKER_BALANCE_PROPERTY,
                                account.balance()
                        );
                    } catch (ReflectiveOperationException rollbackException) {
                        logPtm2Failure("Could not restore a PTM2 account after a failed transfer", rollbackException);
                    }
                }
                throw exception;
            }
            return true;
        }

        private static String playerName(ServerLevel level, UUID playerId) {
            ServerPlayer online = level.getServer().getPlayerList().getPlayer(playerId);
            if (online != null) {
                return online.getGameProfile().getName();
            }
            Optional<GameProfile> cached = level.getServer().getProfileCache().get(playerId);
            return cached.map(GameProfile::getName).orElse(null);
        }
    }

    private record Ptm2Account(int mapId, double balance) {
    }
}
