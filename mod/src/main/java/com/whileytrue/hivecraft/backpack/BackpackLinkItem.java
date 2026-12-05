package com.whileytrue.hivecraft.backpack;

import java.util.List;
import java.util.function.Consumer;
import net.minecraft.world.item.ItemStack;
import net.p3pp3rf1y.sophisticatedbackpacks.Config;
import net.p3pp3rf1y.sophisticatedcore.api.IStorageWrapper;
import net.p3pp3rf1y.sophisticatedcore.upgrades.UpgradeItemBase;
import net.p3pp3rf1y.sophisticatedcore.upgrades.UpgradeType;
import net.p3pp3rf1y.sophisticatedcore.upgrades.UpgradeWrapperBase;

/**
 * The Backpack Link: a Sophisticated Backpacks upgrade that does nothing inside the backpack and
 * is what a {@link BackpackManagerBlock} looks for. A backpack carrying it, on the player a
 * manager's memory card names, can be read and have items put in and taken out by a computer; a
 * backpack without it is nobody's business. It has no settings tab and cannot be switched off:
 * taking it out is the switch.
 *
 * <p>This class and {@link Backpacks} are the only ones that touch Sophisticated Backpacks; the
 * item is registered only when that mod is loaded.
 */
public final class BackpackLinkItem extends UpgradeItemBase<BackpackLinkItem.Wrapper> {
    public static final UpgradeType<Wrapper> TYPE = new UpgradeType<>(Wrapper::new);

    public BackpackLinkItem() {
        super(Config.SERVER.maxUpgradesPerStorage);
    }

    @Override
    public UpgradeType<Wrapper> getType() {
        return TYPE;
    }

    @Override
    public List<UpgradeConflictDefinition> getUpgradeConflicts() {
        return List.of();
    }

    public static final class Wrapper extends UpgradeWrapperBase<Wrapper, BackpackLinkItem> {
        public Wrapper(IStorageWrapper storage, ItemStack upgrade, Consumer<ItemStack> saveHandler) {
            super(storage, upgrade, saveHandler);
        }

        @Override
        public boolean hideSettingsTab() {
            return true;
        }

        @Override
        public boolean canBeDisabled() {
            return false;
        }
    }
}
