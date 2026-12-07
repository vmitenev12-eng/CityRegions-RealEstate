package com.cityregions.realestate.region;

import com.cityregions.realestate.permission.PermissionLevels;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class LittleTilesRegionBridge {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String ACTION_INTERACT = "team.creative.littletiles.common.action.LittleActionDestroy";
    private static final String ACTION_BOXES = "team.creative.littletiles.common.action.LittleActionBoxes";
    private static final String ACTION_PLACE = "team.creative.littletiles.common.action.LittleActionPlace";
    private static final String BLOCK_COLLECTION = "team.creative.littletiles.common.block.little.tile.collection.LittleBlockCollection";
    private static final ThreadLocal<PermissionScope> ACTIVE_SCOPE = new ThreadLocal<>();

    private LittleTilesRegionBridge() {
    }

    public static boolean begin(ServerPlayer player, Object action) {
        ACTIVE_SCOPE.remove();
        try {
            List<ChangedBox> changes = changedBoxes(player, action);
            boolean watched = PermissionLevels.effectiveLevel(player) < 3;
            if (watched) {
                LOGGER.debug("LittleTiles action {} by {}: {} checked box(es){}",
                        action.getClass().getSimpleName(), player.getGameProfile().getName(),
                        changes == null ? "no" : changes.size(),
                        changes == null || changes.isEmpty() ? " (not restricted)"
                                : " first=" + changes.get(0).pos() + " " + changes.get(0).box());
            }
            if (changes == null || changes.isEmpty()) {
                return true;
            }

            Set<BlockPos> microAllowedPositions = new HashSet<>();
            boolean usesMicroAccess = false;
            for (ChangedBox change : changes) {
                if (RegionEvents.allowed(player, change.pos(), Region.Flag.BUILD)) {
                    continue;
                }
                if (containsStructureAt(player, change.pos())
                        || !RegionEvents.mayModifyBoundaryMicroBlock(player, change.pos(), change.box())) {
                    logDenial(player, change);
                    resync(player, action, changes);
                    player.displayClientMessage(
                            net.minecraft.network.chat.Component.literal("У вас нет разрешения изменить этот мини-блок."),
                            true
                    );
                    return false;
                }
                usesMicroAccess = true;
                microAllowedPositions.add(change.pos().immutable());
            }

            if (usesMicroAccess) {
                ACTIVE_SCOPE.set(new PermissionScope(player.getUUID(), Set.copyOf(microAllowedPositions)));
            }
            return true;
        } catch (ReflectiveOperationException exception) {
            LOGGER.warn("Could not inspect a LittleTiles action; micro-access will not be granted.", exception);
            return true;
        }
    }

    public static void finish() {
        ACTIVE_SCOPE.remove();
    }

    @SuppressWarnings("unchecked")
    public static <T> T failedResult(Object action) {
        try {
            return (T) invoke(action, "failed");
        } catch (ReflectiveOperationException exception) {
            LOGGER.error("Could not retrieve the failed result for a LittleTiles action.", exception);
            return null;
        }
    }

    public static boolean mayBypassBuild(ServerPlayer player, BlockPos pos) {
        PermissionScope scope = ACTIVE_SCOPE.get();
        if (scope == null || !scope.player().equals(player.getUUID()) || !scope.positions().contains(pos)) {
            return false;
        }
        for (StackTraceElement frame : Thread.currentThread().getStackTrace()) {
            if (frame.getClassName().equals("team.creative.littletiles.server.level.handler.LittleActionHandlerServer")
                    && frame.getMethodName().equals("execute")
                    || frame.getClassName().equals("team.creative.littletiles.common.action.LittleAction")
                    && frame.getMethodName().equals("executeServer")) {
                return true;
            }
        }
        return false;
    }

    private static List<ChangedBox> changedBoxes(ServerPlayer player, Object action) throws ReflectiveOperationException {
        String className = action.getClass().getName();
        if (isAction(action, ACTION_INTERACT)) {
            return destroyInteraction(player, action);
        }
        if (isAction(action, ACTION_BOXES)) {
            return destroyBoxes(action);
        }
        if (isAction(action, ACTION_PLACE)) {
            return placePreview(action);
        }
        if (className.startsWith("team.creative.littletiles.common.action.")) {
            return null;
        }
        return null;
    }

    private static boolean containsStructureAt(ServerPlayer player, BlockPos pos) throws ReflectiveOperationException {
        Object blockEntity = player.level().getBlockEntity(pos);
        if (blockEntity == null || !blockEntity.getClass().getName().equals(
                "team.creative.littletiles.common.block.entity.BETiles")) {
            return false;
        }
        Object groups = invoke(blockEntity, "groups");
        if (!(groups instanceof Iterable<?> parents)) {
            return false;
        }
        for (Object parent : parents) {
            if (Boolean.TRUE.equals(invoke(parent, "isStructure"))) {
                return true;
            }
        }
        return false;
    }

    private static List<ChangedBox> destroyInteraction(ServerPlayer player, Object action) throws ReflectiveOperationException {
        BlockPos pos = (BlockPos) fieldValue(action, "blockPos");
        if (pos == null || RegionEvents.allowed(player, pos, Region.Flag.BUILD)) {
            return null;
        }

        Object animationId = fieldValue(action, "uuid");
        if (animationId != null) {
            return List.of();
        }

        Object hitStart = fieldValue(action, "pos");
        Object hitEnd = fieldValue(action, "look");
        if (!(hitStart instanceof Vec3 start) || !(hitEnd instanceof Vec3 end)) {
            return List.of(wholeBlock(pos));
        }

        Object blockEntity = player.level().getBlockEntity(pos);
        if (blockEntity == null || !blockEntity.getClass().getName().equals(
                "team.creative.littletiles.common.block.entity.BETiles")) {
            return List.of(wholeBlock(pos));
        }

        Object context = invoke(blockEntity, "getFocusedTile", start, end);
        if (context == null || Boolean.FALSE.equals(invoke(context, "isComplete"))) {
            return List.of(wholeBlock(pos));
        }
        Object submittedBox = fieldValue(context, "box");
        int gridCount = numberField(invoke(blockEntity, "getGrid"), "count");
        Vec3 serverStart = player.getEyePosition();
        Vec3 serverLook = player.getViewVector(1.0F);
        Class<?> playerUtils = Class.forName(
                "team.creative.creativecore.common.util.mc.PlayerUtils",
                false,
                action.getClass().getClassLoader()
        );
        Object reachValue = invokeStatic(playerUtils, "getReach", player);
        if (!(reachValue instanceof Number reachNumber)) {
            return List.of(wholeBlock(pos));
        }
        double reach = reachNumber.doubleValue();
        Object serverContext = invoke(
                blockEntity,
                "getFocusedTile",
                serverStart,
                serverStart.add(serverLook.scale(reach))
        );
        if (serverContext == null || Boolean.FALSE.equals(invoke(serverContext, "isComplete"))
                || !changedBox(pos, submittedBox, gridCount).box()
                .equals(changedBox(pos, fieldValue(serverContext, "box"), gridCount).box())) {
            return List.of(wholeBlock(pos));
        }
        Object parent = fieldValue(context, "parent");
        if (Boolean.TRUE.equals(invoke(parent, "isStructure"))) {
            return List.of(wholeBlock(pos));
        }
        return List.of(changedBox(pos, submittedBox, gridCount));
    }

    private static List<ChangedBox> destroyBoxes(Object action) throws ReflectiveOperationException {
        Object boxes = fieldValue(action, "boxes");
        if (boxes == null) {
            return List.of();
        }
        int gridCount = numberField(boxes, "grid", "count");
        Object blockWise = invoke(boxes, "generateBlockWise");
        Object entries = blockWise instanceof Map<?, ?> map ? map.entrySet() : invoke(blockWise, "entrySet");
        if (!(entries instanceof Iterable<?> positions)) {
            LOGGER.warn("Unexpected LittleTiles block map {}; the action is not restricted.", blockWise);
            return List.of();
        }

        List<ChangedBox> changes = new ArrayList<>();
        for (Object value : positions) {
            if (!(value instanceof Map.Entry<?, ?> entry)
                    || !(entry.getKey() instanceof BlockPos pos)
                    || !(entry.getValue() instanceof Iterable<?> blockBoxes)) {
                return List.of();
            }
            for (Object box : blockBoxes) {
                changes.add(changedBox(pos, box, gridCount));
            }
        }
        return changes;
    }

    private static List<ChangedBox> placePreview(Object action) throws ReflectiveOperationException {
        Object preview = fieldValue(action, "preview");
        Object group = fieldValue(preview, "previews");
        if (preview == null || group == null) {
            return List.of();
        }
        if (Boolean.TRUE.equals(invoke(group, "hasStructureIncludeChildren"))
                || Boolean.TRUE.equals(invoke(group, "hasChildren"))) {
            // Structures and grouped previews never get micro-access: every block they touch needs full build rights.
            List<ChangedBox> whole = new ArrayList<>();
            if (invoke(preview, "getPositions") instanceof Iterable<?> touched) {
                for (Object value : touched) {
                    if (value instanceof BlockPos pos) {
                        whole.add(wholeBlock(pos));
                    }
                }
            }
            return whole;
        }

        Object position = fieldValue(preview, "position");
        BlockPos origin = (BlockPos) invoke(position, "getPos");
        Object offset = invoke(position, "getVec");
        Object grid = invoke(group, "getGrid");
        if (origin == null || offset == null || grid == null) {
            return List.of();
        }

        ClassLoader loader = action.getClass().getClassLoader();
        Class<?> collectionClass = Class.forName(BLOCK_COLLECTION, false, loader);
        Constructor<?> constructor = findConstructor(collectionClass, origin, grid);
        Object collection = constructor.newInstance(origin, grid);
        invokeCompatible(collection, "add", group, offset);
        Object entries = invoke(collection, "entrySet");
        if (!(entries instanceof Iterable<?> positions)) {
            return List.of();
        }

        List<ChangedBox> changes = new ArrayList<>();
        for (Object value : positions) {
            if (!(value instanceof Map.Entry<?, ?> entry)) {
                return List.of();
            }
            if (!(entry.getKey() instanceof BlockPos pos) || !(entry.getValue() instanceof Iterable<?> tiles)) {
                return List.of();
            }
            for (Object tile : tiles) {
                if (!(tile instanceof Iterable<?> tileBoxes)) {
                    return List.of();
                }
                for (Object box : tileBoxes) {
                    changes.add(changedBox(pos, box, numberField(grid, "count")));
                }
            }
        }
        return changes;
    }

    private static ChangedBox wholeBlock(BlockPos pos) {
        return new ChangedBox(pos.immutable(), new MicroBox(0, 0, 0, 16, 16, 16, 16));
    }

    private static void logDenial(ServerPlayer player, ChangedBox change) {
        try {
            RegionData data = RegionData.get(player.serverLevel());
            String dimension = player.level().dimension().location().toString();
            Region property = data.effectivePropertyAt(change.pos(), dimension);
            StringBuilder neighbours = new StringBuilder();
            for (net.minecraft.core.Direction side : change.box().boundaryFaces()) {
                Region next = data.effectivePropertyAt(change.pos().relative(side), dimension);
                neighbours.append(' ').append(side).append("->")
                        .append(next == null ? "-" : next.id() + "/owner=" + next.owner() + "/tenant=" + next.tenant());
            }
            LOGGER.info("LittleTiles edit denied for {} (level {}) at {} box {}; property={} owner={} tenant={} buildFlag={} boundary:{}",
                    player.getGameProfile().getName(), PermissionLevels.effectiveLevel(player), change.pos(), change.box(),
                    property == null ? "-" : property.id(),
                    property == null ? "-" : property.owner(),
                    property == null ? "-" : property.tenant(),
                    property == null ? "-" : property.flag(Region.Flag.BUILD),
                    neighbours.length() == 0 ? " none (not a thin boundary layer)" : neighbours);
        } catch (RuntimeException exception) {
            LOGGER.info("LittleTiles edit denied for {} at {}", player.getGameProfile().getName(), change.pos());
        }
    }

    /**
     * A refused action leaves the client showing what it expected to happen. Ask LittleTiles to resend
     * the real state of every touched block and resend the inventory so no items stay "spent".
     */
    private static void resync(ServerPlayer player, Object action, List<ChangedBox> changes) {
        try {
            Class<?> actionClass = Class.forName(
                    "team.creative.littletiles.common.action.LittleAction", false, action.getClass().getClassLoader());
            Set<BlockPos> done = new HashSet<>();
            for (ChangedBox change : changes) {
                if (done.add(change.pos())) {
                    invokeStatic(actionClass, "sendBlockResetToClient", player.level(), player, change.pos());
                }
            }
        } catch (ReflectiveOperationException | RuntimeException exception) {
            LOGGER.warn("Could not resend LittleTiles blocks after a refused action.", exception);
        }
        player.containerMenu.sendAllDataToRemote();
        player.inventoryMenu.sendAllDataToRemote();
    }

    private static ChangedBox changedBox(BlockPos pos, Object box, int gridCount) throws ReflectiveOperationException {
        return new ChangedBox(
                pos,
                new MicroBox(
                        numberField(box, "minX"),
                        numberField(box, "minY"),
                        numberField(box, "minZ"),
                        numberField(box, "maxX"),
                        numberField(box, "maxY"),
                        numberField(box, "maxZ"),
                        gridCount
                )
        );
    }

    private static boolean isAction(Object action, String targetClassName) {
        for (Class<?> type = action.getClass(); type != null; type = type.getSuperclass()) {
            if (targetClassName.equals(type.getName())) {
                return true;
            }
        }
        return false;
    }

    private static Object fieldValue(Object instance, String name) throws ReflectiveOperationException {
        if (instance == null) {
            return null;
        }
        for (Class<?> type = instance.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(instance);
            } catch (NoSuchFieldException ignored) {
                // Continue through the action's parent classes.
            }
        }
        throw new NoSuchFieldException(instance.getClass().getName() + "." + name);
    }

    private static int numberField(Object instance, String name) throws ReflectiveOperationException {
        return number(fieldValue(instance, name));
    }

    private static int numberField(Object instance, String nestedName, String name) throws ReflectiveOperationException {
        return numberField(fieldValue(instance, nestedName), name);
    }

    private static int number(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        throw new IllegalArgumentException("Expected numeric LittleTiles coordinate, got " + value);
    }

    private static Object invoke(Object instance, String name, Object... args) throws ReflectiveOperationException {
        if (instance == null) {
            return null;
        }
        Method method = findMethod(instance.getClass(), name, args);
        method.setAccessible(true);
        try {
            return method.invoke(instance, args);
        } catch (InvocationTargetException exception) {
            Throwable cause = exception.getCause();
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw exception;
        }
    }

    private static Object invokeCompatible(Object instance, String name, Object... args) throws ReflectiveOperationException {
        return invoke(instance, name, args);
    }

    private static Object invokeStatic(Class<?> type, String name, Object... args) throws ReflectiveOperationException {
        Method method = findMethod(type, name, args);
        method.setAccessible(true);
        try {
            return method.invoke(null, args);
        } catch (InvocationTargetException exception) {
            Throwable cause = exception.getCause();
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw exception;
        }
    }

    private static Method findMethod(Class<?> type, String name, Object... args) throws NoSuchMethodException {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            for (Method method : current.getDeclaredMethods()) {
                if (method.getName().equals(name) && accepts(method.getParameterTypes(), args)) {
                    return method;
                }
            }
        }
        for (Method method : type.getMethods()) {
            if (method.getName().equals(name) && accepts(method.getParameterTypes(), args)) {
                return method;
            }
        }
        throw new NoSuchMethodException(type.getName() + "." + name);
    }

    private static Constructor<?> findConstructor(Class<?> type, Object... args) throws NoSuchMethodException {
        for (Constructor<?> constructor : type.getDeclaredConstructors()) {
            if (accepts(constructor.getParameterTypes(), args)) {
                constructor.setAccessible(true);
                return constructor;
            }
        }
        throw new NoSuchMethodException(type.getName() + " constructor");
    }

    private static boolean accepts(Class<?>[] parameters, Object[] args) {
        if (parameters.length != args.length) {
            return false;
        }
        for (int i = 0; i < parameters.length; i++) {
            if (args[i] != null && !parameters[i].isInstance(args[i])) {
                return false;
            }
        }
        return true;
    }

    private record ChangedBox(BlockPos pos, MicroBox box) {
    }

    private record PermissionScope(UUID player, Set<BlockPos> positions) {
    }
}
