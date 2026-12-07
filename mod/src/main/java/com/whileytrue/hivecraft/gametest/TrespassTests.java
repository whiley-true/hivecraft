package com.whileytrue.hivecraft.gametest;

import com.whileytrue.hivecraft.potion.Trespass;
import com.whileytrue.hivecraft.world.HiveWorldData;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Game tests for the Potion of Trespass's recipe (potion/): {@code gradlew runGameTestServer} in mod/.
 * Only loaded by the game test server: NeoForge leaves this class alone in a normal game.
 */
@GameTestHolder("hivecraft")
@PrefixGameTestTemplate(false)
public class TrespassTests {
    @GameTest(template = "empty", batch = "trespass")
    public static void craftedOnlyWhereTheSetupHasIt(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        HiveWorldData data = HiveWorldData.get(server);
        String before = data.setup();
        ItemStack eye = new ItemStack(Items.ENDER_EYE), diamond = new ItemStack(Items.DIAMOND), gold = new ItemStack(Items.GOLD_BLOCK);
        CraftingInput grid = CraftingInput.of(3, 3, List.of(
                eye, diamond, eye,
                gold, new ItemStack(Items.GLASS_BOTTLE), gold,
                eye, diamond, eye));
        try {
            data.setSetup("");
            helper.assertTrue(crafted(helper, grid).isEmpty(), "a world with no setup has no Potion of Trespass to craft");
            data.setSetup("{\"hivecraft\": {\"colony\": {\"enemy_colony_entry\": \"off\", \"potion_of_trespass\": false}}}");
            helper.assertTrue(crafted(helper, grid).isEmpty(), "nor has one whose setup has the potion off");
            data.setSetup("{\"hivecraft\": {\"colony\": {\"enemy_colony_entry\": \"on\"}}}");
            helper.assertTrue(crafted(helper, grid).isEmpty(), "nor one whose setup does not speak of it");
            data.setSetup("{\"hivecraft\": {\"colony\": {\"enemy_colony_entry\": \"off\", \"potion_of_trespass\": true}}}");
            helper.assertTrue(crafted(helper, grid).is(Trespass.ITEM.get()), "a world whose setup has the potion on crafts it");
            data.setSetup("{\"hivecraft\": {\"colony\": {\"enemy_colony_entry\": \"on\", \"potion_of_trespass\": true}}}");
            helper.assertTrue(crafted(helper, grid).is(Trespass.ITEM.get()), "and so does one where entering is allowed and the potion has nothing to do");
        } finally {
            data.setSetup(before);
        }
        helper.succeed();
    }

    /** What the grid makes in the test's world: nothing where no recipe matches. */
    private static ItemStack crafted(GameTestHelper helper, CraftingInput grid) {
        return helper.getLevel().getServer().getRecipeManager().getRecipeFor(RecipeType.CRAFTING, grid, helper.getLevel())
                .map(recipe -> recipe.value().assemble(grid, helper.getLevel().registryAccess())).orElse(ItemStack.EMPTY);
    }
}
