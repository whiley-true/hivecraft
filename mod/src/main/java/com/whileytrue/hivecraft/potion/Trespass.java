package com.whileytrue.hivecraft.potion;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.whileytrue.hivecraft.HiveCraft;
import com.whileytrue.hivecraft.world.HiveWorldData;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * The Potion of Trespass: a player who drinks one has the Trespass effect for a while, which is what lets
 * them into an enemy colony where the setup keeps enemies out ({@code hivecraft.colony.enemy_colony_entry}).
 *
 * It is crafted ({@code data/hivecraft/recipe/potion_of_trespass.json}), and dear: four eyes of ender, two
 * diamonds and two blocks of gold round a glass bottle. The recipe only works in a world whose setup has
 * the potion on ({@code hivecraft.colony.potion_of_trespass}): in any other world, one with no setup
 * included, the ingredients make nothing, by hand or in a machine ({@link TrespassRecipe}).
 *
 * The potion's switch does not depend on the entry rule: with it on the potion is crafted whether entering
 * is allowed (when it has nothing to do) or not, and the host can change either once the world exists.
 *
 * The effect is a mark: the rule that drains or keeps out enemies (colony/ColonyRules) leaves alone a player
 * who has it. How many potions a team may hold is {@link TrespassLimit}'s.
 */
public final class Trespass {
    private Trespass() {}

    /** How long one potion lasts: three minutes, in ticks. */
    public static final int TICKS = 3 * 60 * 20;
    /** The potion's and the effect's colour: the purple of an ender chest's motes. */
    public static final int COLOUR = 0x8A3FD1;

    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(HiveCraft.ID);
    private static final DeferredRegister<MobEffect> EFFECTS = DeferredRegister.create(Registries.MOB_EFFECT, HiveCraft.ID);
    private static final DeferredRegister<RecipeSerializer<?>> RECIPES = DeferredRegister.create(Registries.RECIPE_SERIALIZER, HiveCraft.ID);

    public static final DeferredHolder<MobEffect, MobEffect> EFFECT = EFFECTS.register("trespass",
            () -> new MobEffect(MobEffectCategory.BENEFICIAL, COLOUR) {});
    public static final DeferredItem<TrespassPotionItem> ITEM = ITEMS.register("potion_of_trespass",
            () -> new TrespassPotionItem(new Item.Properties().stacksTo(16).rarity(Rarity.RARE)));
    public static final DeferredHolder<RecipeSerializer<?>, TrespassRecipe.Serializer> RECIPE = RECIPES.register("trespass_potion",
            TrespassRecipe.Serializer::new);

    public static void register(IEventBus modBus) {
        ITEMS.register(modBus);
        EFFECTS.register(modBus);
        RECIPES.register(modBus);
        modBus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() == CreativeModeTabs.FOOD_AND_DRINKS) event.accept(ITEM);
        });
    }

    /**
     * Whether the potion can be crafted in this level. A client's own level says yes: only the server
     * decides what a crafting grid makes, and the client's copy of the recipe is there to be shown.
     */
    static boolean craftable(Level level) {
        MinecraftServer server = level.getServer();
        return server == null || enabled(server);
    }

    /** Whether this world's setup has the Potion of Trespass on. A world with no setup has not. */
    public static boolean enabled(MinecraftServer server) {
        return enabledIn(HiveWorldData.get(server).setup());
    }

    /** Whether a setup, as the app sends it, has the Potion of Trespass on. */
    public static boolean enabledIn(String setup) {
        if (setup.isEmpty()) return false;
        try {
            JsonElement on = child(child(JsonParser.parseString(setup).getAsJsonObject(), "hivecraft"), "colony").get("potion_of_trespass");
            return on != null && on.isJsonPrimitive() && on.getAsJsonPrimitive().isBoolean() && on.getAsBoolean();
        } catch (RuntimeException e) { // a setup that cannot be read turns nothing on
            return false;
        }
    }

    private static JsonObject child(JsonObject of, String name) {
        JsonElement found = of.get(name);
        return found != null && found.isJsonObject() ? found.getAsJsonObject() : new JsonObject();
    }
}
