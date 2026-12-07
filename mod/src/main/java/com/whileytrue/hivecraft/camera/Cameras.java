package com.whileytrue.hivecraft.camera;

import com.whileytrue.hivecraft.HiveCraft;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SimpleCraftingRecipeSerializer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * The cameras, for the app's Social page: a digital camera, a selfie stick, and the two together, a selfie
 * camera, which most players start with (world/FirstStart). They need no power.
 *
 *   digital camera   takes photos of what its player looks at, or of its own player from the end of their
 *                    arm ({@link #ARM} blocks away, and no nearer or further)
 *   selfie stick     nothing alone: it holds a camera away from its player. It has a length, 1 to 3, which
 *                    is how far it reaches past the arm ({@link #REACH}: 4, 6 and 8 blocks; 6, 10 and 16
 *                    from mod 2.70.0 to 2.72.0), kept in its custom data
 *   selfie camera    a camera on a stick: photos as a camera takes them, or of its own player from anywhere
 *                    between the end of their arm and the end of the stick beyond it. It keeps the length of
 *                    the stick it was made with
 *
 * Crafting (data/hivecraft/recipe; the last three are {@link CameraRecipe}, which recipe books do not list,
 * so each item's tooltip says them):
 *   a camera and a stick, anywhere in a grid, make a selfie camera
 *   a selfie camera alone in a grid comes apart: the camera is taken, the stick is left in the grid
 *   a stick, or a selfie camera, with two wooden sticks is one longer, up to 3
 *
 * Using a camera opens its viewfinder (client/Viewfinder), where its player takes a photo, looks at it
 * (client/PhotoScreen) and saves it to their reel in the app (camera/Photos). A player taking a selfie is
 * drawn holding the camera out, its stick as long as it is held just now, for every player who sees them
 * (camera/Selfies, client/SelfieStick).
 */
public final class Cameras {
    /** How far a stick of each length reaches past the arm that holds it, in blocks: length 1 first. */
    public static final int[] REACH = {4, 6, 8};
    /** How far from its player an arm holds a camera, in blocks: where a selfie without a stick is taken from, and where a stick begins. */
    public static final double ARM = 2;
    /** The key in a stick's or a selfie camera's custom data that holds its length, where it is more than 1. */
    public static final String LENGTH = "hivecraft_stick_length";

    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(HiveCraft.ID);
    private static final DeferredRegister<RecipeSerializer<?>> RECIPES = DeferredRegister.create(Registries.RECIPE_SERIALIZER, HiveCraft.ID);

    public static final DeferredItem<Item> DIGITAL_CAMERA = ITEMS.register("digital_camera", () -> new CameraItem(false));
    public static final DeferredItem<Item> SELFIE_STICK = ITEMS.register("selfie_stick", () -> new CameraItem(true));
    public static final DeferredItem<Item> SELFIE_CAMERA = ITEMS.register("selfie_camera", () -> new CameraItem(true));

    public static final DeferredHolder<RecipeSerializer<?>, SimpleCraftingRecipeSerializer<CameraRecipe>> ON_STICK = RECIPES.register("camera_on_stick",
            () -> new SimpleCraftingRecipeSerializer<>(category -> new CameraRecipe(CameraRecipe.Kind.ON_STICK, category)));
    public static final DeferredHolder<RecipeSerializer<?>, SimpleCraftingRecipeSerializer<CameraRecipe>> OFF_STICK = RECIPES.register("camera_off_stick",
            () -> new SimpleCraftingRecipeSerializer<>(category -> new CameraRecipe(CameraRecipe.Kind.OFF_STICK, category)));
    public static final DeferredHolder<RecipeSerializer<?>, SimpleCraftingRecipeSerializer<CameraRecipe>> LONGER = RECIPES.register("longer_stick",
            () -> new SimpleCraftingRecipeSerializer<>(category -> new CameraRecipe(CameraRecipe.Kind.LONGER, category)));

    private Cameras() {
    }

    public static void register(IEventBus modBus) {
        ITEMS.register(modBus);
        RECIPES.register(modBus);
        modBus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() != CreativeModeTabs.TOOLS_AND_UTILITIES) return;
            event.accept(DIGITAL_CAMERA.get());
            event.accept(SELFIE_STICK.get());
            event.accept(SELFIE_CAMERA.get());
        });
    }

    /** What a player's own game does when they use a camera: it opens the viewfinder (client/Viewfinder sets this; a server has none). */
    public static java.util.function.Consumer<net.minecraft.world.InteractionHand> viewfinder = hand -> { };

    /** Whether this takes photos: a digital camera, or a selfie camera. */
    public static boolean takesPhotos(ItemStack stack) {
        return stack.is(DIGITAL_CAMERA.get()) || stack.is(SELFIE_CAMERA.get());
    }

    /** Whether a player has a camera on them. */
    public static boolean carries(net.minecraft.world.entity.player.Player player) {
        return player.getInventory().contains(Cameras::takesPhotos);
    }

    /** Whether this has a stick: a selfie stick, or a selfie camera. */
    public static boolean hasStick(ItemStack stack) {
        return stack.is(SELFIE_STICK.get()) || stack.is(SELFIE_CAMERA.get());
    }

    /** A stick's length, or that of a selfie camera's stick: 1 to 3. */
    public static int length(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        int length = data == null || !data.contains(LENGTH) ? 1 : data.copyTag().getInt(LENGTH);
        return Math.max(1, Math.min(REACH.length, length));
    }

    /** How far a stick, or a selfie camera's, reaches, in blocks. */
    public static int reach(ItemStack stack) {
        return REACH[length(stack) - 1];
    }

    /** The furthest from its player this camera takes a selfie from: the arm, and the stick where it has one. */
    public static double furthest(ItemStack stack) {
        return ARM + (hasStick(stack) ? reach(stack) : 0);
    }

    public static ItemStack withLength(ItemStack stack, int length) {
        int kept = Math.max(1, Math.min(REACH.length, length));
        if (kept > 1) CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putInt(LENGTH, kept));
        return stack;
    }

    /** A camera, a stick or the two together: one to a slot, with what it is for and how it is crafted in its tooltip. */
    private static final class CameraItem extends Item {
        private final boolean stick;

        CameraItem(boolean stick) {
            super(new Item.Properties().stacksTo(1));
            this.stick = stick;
        }

        /** A camera in the hand opens its viewfinder, on its player's own game: the server has nothing to do. */
        @Override
        public net.minecraft.world.InteractionResultHolder<ItemStack> use(net.minecraft.world.level.Level level, net.minecraft.world.entity.player.Player player,
                net.minecraft.world.InteractionHand hand) {
            ItemStack stack = player.getItemInHand(hand);
            if (!takesPhotos(stack)) return net.minecraft.world.InteractionResultHolder.pass(stack);
            if (level.isClientSide) viewfinder.accept(hand);
            return net.minecraft.world.InteractionResultHolder.consume(stack);
        }

        @Override
        public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            tooltip.add(Component.translatable(this.getDescriptionId() + ".tooltip").withStyle(ChatFormatting.GRAY));
            if (this.stick) {
                tooltip.add(Component.translatable("hivecraft.camera.reach", reach(stack)).withStyle(ChatFormatting.DARK_AQUA));
                if (length(stack) < REACH.length) tooltip.add(Component.translatable("hivecraft.camera.longer").withStyle(ChatFormatting.DARK_GRAY));
            }
            if (stack.is(SELFIE_CAMERA.get())) tooltip.add(Component.translatable("hivecraft.camera.apart").withStyle(ChatFormatting.DARK_GRAY));
            if (stack.is(DIGITAL_CAMERA.get())) tooltip.add(Component.translatable("hivecraft.camera.together").withStyle(ChatFormatting.DARK_GRAY));
        }
    }
}
