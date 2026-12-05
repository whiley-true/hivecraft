package com.whileytrue.hivecraft.colony;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.HiringMode;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.buildings.modules.IAssignsJob;
import com.minecolonies.api.colony.buildings.modules.IMinimumStockModule;
import com.minecolonies.api.colony.buildings.modules.settings.ISetting;
import com.minecolonies.api.colony.buildings.modules.settings.ISettingKey;
import com.minecolonies.api.colony.buildings.modules.settings.IStringSetting;
import com.minecolonies.api.colony.permissions.Rank;
import com.minecolonies.api.colony.workorders.IServerWorkOrder;
import com.minecolonies.core.colony.buildings.modules.SettingsModule;
import com.minecolonies.core.colony.buildings.modules.settings.BoolSetting;
import com.minecolonies.core.colony.buildings.modules.settings.IntSetting;
import com.mojang.authlib.GameProfile;
import dan200.computercraft.api.lua.IArguments;
import dan200.computercraft.api.lua.LuaException;
import dan200.computercraft.api.lua.LuaFunction;
import dan200.computercraft.api.peripheral.IPeripheral;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

/**
 * What a computer can change in a colony. Advanced Peripherals' Colony Integrator reads a colony;
 * this is the other half: each method does what a button in a MineColonies window does, through
 * the same calls MineColonies' own windows end in.
 *
 * <p>The bridge works in the colony it stands in and with the standing of the player who placed
 * it: that player must be the colony's owner or an officer, or every method refuses. Huts are
 * named by the position of their hut block, as a table {@code {x=, y=, z=}} (what the Colony
 * Integrator's {@code getBuildings()} gives as {@code location}); citizens and work orders by
 * their ids from the same peripheral.
 *
 * <p>Written against MineColonies 1.1.1403. Every method runs on the server thread.
 */
public final class ColonyBridgePeripheral implements IPeripheral {
    private final ColonyBridgeBlockEntity bridge;

    ColonyBridgePeripheral(ColonyBridgeBlockEntity bridge) {
        this.bridge = bridge;
    }

    @Override
    public String getType() {
        return "colony_bridge";
    }

    @Override
    public boolean equals(@Nullable IPeripheral other) {
        return other instanceof ColonyBridgePeripheral that && that.bridge == bridge;
    }

    @Override
    public Object getTarget() {
        return bridge;
    }

    // ---- who and where ----------------------------------------------------------------------

    /** Whether the bridge can act: it stands in a colony whose owner or officer placed it. The second value says why not. */
    @LuaFunction(mainThread = true)
    public final Object[] isReady() {
        try {
            colony();
            return new Object[] {true};
        } catch (LuaException e) {
            return new Object[] {false, e.getMessage()};
        }
    }

    /** The name of the player the bridge acts as. */
    @LuaFunction(mainThread = true)
    public final String getOwner() {
        return bridge.ownerName();
    }

    // ---- a hut's settings -------------------------------------------------------------------

    /** Every setting of a hut: {@code {key=, kind="bool"|"int"|"choice"|"other", value=, options={...}}}. */
    @LuaFunction(mainThread = true)
    public final List<Map<String, Object>> getSettings(Map<?, ?> hut) throws LuaException {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map.Entry<ISettingKey<?>, ISetting<?>> entry : settings(settingsOf(building(hut))).entrySet()) {
            ISetting<?> setting = entry.getValue();
            Map<String, Object> row = new HashMap<>();
            row.put("key", entry.getKey().getUniqueId().toString());
            if (setting instanceof BoolSetting bool) {
                row.put("kind", "bool");
                row.put("value", bool.getValue());
            } else if (setting instanceof IntSetting number) {
                row.put("kind", "int");
                row.put("value", number.getValue());
            } else if (setting instanceof IStringSetting<?> choice) {
                row.put("kind", "choice");
                row.put("value", String.valueOf(choice.getValue()));
                row.put("options", new ArrayList<>(choice.getSettings()));
            } else {
                row.put("kind", "other");
                row.put("value", String.valueOf(setting.getValue()));
            }
            out.add(row);
        }
        out.sort((a, b) -> String.valueOf(a.get("key")).compareTo(String.valueOf(b.get("key"))));
        return out;
    }

    /** {@code setSetting(hut, key, value)}: a boolean, a number or one of a choice's options, by the setting's kind. */
    @LuaFunction(mainThread = true)
    public final void setSetting(IArguments args) throws LuaException {
        IBuilding building = building(args.getTable(0));
        String wanted = args.getString(1);
        SettingsModule module = settingsOf(building);
        for (Map.Entry<ISettingKey<?>, ISetting<?>> entry : settings(module).entrySet()) {
            String key = entry.getKey().getUniqueId().toString();
            if (!key.equals(wanted) && !entry.getKey().getUniqueId().getPath().equals(wanted)) continue;
            ISetting<?> setting = entry.getValue();
            if (setting instanceof BoolSetting bool) {
                if (bool.getValue() != args.getBoolean(2)) bool.trigger();
            } else if (setting instanceof IntSetting number) {
                number.setValue(args.getInt(2));
            } else if (setting instanceof IStringSetting<?> choice) {
                String value = args.getString(2);
                if (!choice.getSettings().contains(value)) {
                    throw new LuaException("'" + value + "' is not an option of " + key + ": " + String.join(", ", choice.getSettings()));
                }
                setChoice(choice, value);
            } else {
                throw new LuaException(key + " is not a setting the bridge can change");
            }
            try {
                module.updateSetting(entry.getKey(), setting, actor()); // what the hut's window does on a click
            } catch (RuntimeException e) {
                throw new LuaException("MineColonies refused the change: " + e);
            }
            building.markDirty();
            return;
        }
        throw new LuaException("this hut has no setting '" + wanted + "'");
    }

    @SuppressWarnings("unchecked")
    private static void setChoice(IStringSetting<?> choice, String value) {
        ((IStringSetting<String>) choice).set(value);
    }

    // ---- who works where --------------------------------------------------------------------

    /** Gives the citizen the job of this hut. False when the hut is full or MineColonies will not have them. */
    @LuaFunction(mainThread = true)
    public final boolean hire(Map<?, ?> hut, int citizenId) throws LuaException {
        IAssignsJob jobs = jobsOf(building(hut));
        ICitizenData citizen = citizen(citizenId);
        if (citizen.getWorkBuilding() != null) {
            throw new LuaException(citizen.getName() + " already works at " + position(citizen.getWorkBuilding().getPosition()) + ": fire them there first");
        }
        citizen.setPaused(false);
        return jobs.assignCitizen(citizen);
    }

    /** Takes the citizen off this hut's job. False when they did not work here. */
    @LuaFunction(mainThread = true)
    public final boolean fire(Map<?, ?> hut, int citizenId) throws LuaException {
        IAssignsJob jobs = jobsOf(building(hut));
        ICitizenData citizen = citizen(citizenId);
        citizen.setPaused(false);
        return jobs.removeCitizen(citizen);
    }

    /** "default" (the colony's setting), "auto" (MineColonies picks a worker), "manual" or "locked". */
    @LuaFunction(mainThread = true)
    public final void setHiringMode(Map<?, ?> hut, String mode) throws LuaException {
        HiringMode wanted;
        try {
            wanted = HiringMode.valueOf(mode.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new LuaException("hiring mode is default, auto, manual or locked");
        }
        IBuilding building = building(hut);
        jobsOf(building).setHiringMode(wanted);
        building.markDirty();
    }

    /** Stops a citizen working (true) or lets them go on (false). */
    @LuaFunction(mainThread = true)
    public final void setCitizenPaused(int citizenId, boolean paused) throws LuaException {
        citizen(citizenId).setPaused(paused);
    }

    /** Restarts a citizen's work from scratch, as the button in their job window does. */
    @LuaFunction(mainThread = true)
    public final void restartCitizen(int citizenId) throws LuaException {
        citizen(citizenId).scheduleRestart(actor());
    }

    // ---- building work ----------------------------------------------------------------------

    /** Asks for the hut's next level: a work order any builder may take. Errors come back in the colony's chat, as from the window. */
    @LuaFunction(mainThread = true)
    public final void requestUpgrade(Map<?, ?> hut) throws LuaException {
        IBuilding building = building(hut);
        ServerPlayer actor = actor();
        try {
            building.requestUpgrade(actor, BlockPos.ZERO);
        } catch (RuntimeException e) {
            throw new LuaException("MineColonies could not ask for the upgrade: " + e.getMessage());
        }
    }

    /** Asks for the hut to be repaired at its present level. */
    @LuaFunction(mainThread = true)
    public final void requestRepair(Map<?, ?> hut) throws LuaException {
        IBuilding building = building(hut);
        try {
            building.requestRepair(BlockPos.ZERO);
        } catch (RuntimeException e) {
            throw new LuaException("MineColonies could not ask for the repair: " + e.getMessage());
        }
    }

    /** A work order's priority (the Colony Integrator's getWorkOrders() lists them). */
    @LuaFunction(mainThread = true)
    public final void setWorkOrderPriority(int workOrderId, int priority) throws LuaException {
        IServerWorkOrder order = colony().getWorkManager().getWorkOrder(workOrderId);
        if (order == null) throw new LuaException("no work order " + workOrderId);
        order.setPriority(priority);
    }

    /** Takes a work order off the list. */
    @LuaFunction(mainThread = true)
    public final void cancelWorkOrder(int workOrderId) throws LuaException {
        IColony colony = colony();
        if (colony.getWorkManager().getWorkOrder(workOrderId) == null) throw new LuaException("no work order " + workOrderId);
        colony.getWorkManager().removeWorkOrder(workOrderId);
    }

    // ---- the rest of a hut ------------------------------------------------------------------

    /** Keeps at least this many stacks of an item in the hut (a warehouse, or any hut with a minimum stock tab). */
    @LuaFunction(mainThread = true)
    public final void setMinimumStock(Map<?, ?> hut, String item, int stacks) throws LuaException {
        if (stacks < 1) throw new LuaException("stacks must be 1 or more; removeMinimumStock takes the rule away");
        stockOf(building(hut)).addMinimumStock(stack(item), stacks);
    }

    @LuaFunction(mainThread = true)
    public final void removeMinimumStock(Map<?, ?> hut, String item) throws LuaException {
        stockOf(building(hut)).removeMinimumStock(stack(item));
    }

    /** The hut's own name ("" gives it back its ordinary one). */
    @LuaFunction(mainThread = true)
    public final void setHutName(Map<?, ?> hut, String name) throws LuaException {
        if (name.length() > 64) throw new LuaException("a hut's name is 64 characters at most");
        building(hut).setCustomBuildingName(name);
    }

    // ---- finding things ---------------------------------------------------------------------

    /** The colony the bridge stands in, once its owner's standing there is checked. */
    private IColony colony() throws LuaException {
        if (!(bridge.getLevel() instanceof ServerLevel level)) throw new LuaException("the bridge is not in a loaded world");
        if (bridge.owner() == null) throw new LuaException("this bridge has no owner: a player has to place it");
        IColony colony = IColonyManager.getInstance().getIColony(level, bridge.getBlockPos());
        if (colony == null) throw new LuaException("the bridge does not stand inside a colony");
        Rank rank = colony.getPermissions().getRank(bridge.owner());
        if (rank == null || !rank.isColonyManager()) {
            throw new LuaException(bridge.ownerName() + ", who placed this bridge, is not an owner or officer of " + colony.getName());
        }
        return colony;
    }

    /** The bridge's owner as MineColonies wants to see one: a stand-in player with the owner's identity. */
    private ServerPlayer actor() throws LuaException {
        colony();
        return FakePlayerFactory.get((ServerLevel) bridge.getLevel(), new GameProfile(bridge.owner(), bridge.ownerName().isEmpty() ? "bridge" : bridge.ownerName()));
    }

    private IBuilding building(Map<?, ?> hut) throws LuaException {
        BlockPos pos = new BlockPos(coordinate(hut, "x"), coordinate(hut, "y"), coordinate(hut, "z"));
        IBuilding building = colony().getServerBuildingManager().getBuilding(pos);
        if (building == null) throw new LuaException("no hut of this colony at " + position(pos));
        return building;
    }

    private static int coordinate(Map<?, ?> table, String axis) throws LuaException {
        if (!(table.get(axis) instanceof Number number)) throw new LuaException("a hut is named by its position: {x=, y=, z=}");
        return (int) Math.floor(number.doubleValue());
    }

    private static String position(BlockPos pos) {
        return pos.getX() + ", " + pos.getY() + ", " + pos.getZ();
    }

    private ICitizenData citizen(int id) throws LuaException {
        ICitizenData citizen = colony().getCitizenManager().getCivilian(id);
        if (citizen == null) throw new LuaException("no citizen " + id + " in this colony");
        return citizen;
    }

    private static SettingsModule settingsOf(IBuilding building) throws LuaException {
        List<SettingsModule> modules = building.getModules(SettingsModule.class);
        if (modules.isEmpty()) throw new LuaException("this hut has no settings");
        return modules.get(0);
    }

    private static IAssignsJob jobsOf(IBuilding building) throws LuaException {
        List<IAssignsJob> modules = building.getModulesByType(IAssignsJob.class);
        if (modules.isEmpty()) throw new LuaException("nobody works at this hut");
        return modules.get(0);
    }

    private static IMinimumStockModule stockOf(IBuilding building) throws LuaException {
        List<IMinimumStockModule> modules = building.getModulesByType(IMinimumStockModule.class);
        if (modules.isEmpty()) throw new LuaException("this hut keeps no minimum stock");
        return modules.get(0);
    }

    private static ItemStack stack(String id) throws LuaException {
        ResourceLocation name = ResourceLocation.tryParse(id);
        Item item = name == null ? Items.AIR : BuiltInRegistries.ITEM.get(name);
        if (item == Items.AIR) throw new LuaException("no item '" + id + "'");
        return new ItemStack(item);
    }

    private static Field settingsField;

    /** A settings module keeps its settings in a map MineColonies does not hand out. */
    @SuppressWarnings("unchecked")
    private static Map<ISettingKey<?>, ISetting<?>> settings(SettingsModule module) throws LuaException {
        try {
            if (settingsField == null) {
                Field field = SettingsModule.class.getDeclaredField("settings");
                field.setAccessible(true);
                settingsField = field;
            }
            return (Map<ISettingKey<?>, ISetting<?>>) settingsField.get(module);
        } catch (ReflectiveOperationException e) {
            throw new LuaException("this MineColonies keeps its settings differently: " + e);
        }
    }
}
