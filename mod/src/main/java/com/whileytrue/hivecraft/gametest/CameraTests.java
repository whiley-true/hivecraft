package com.whileytrue.hivecraft.gametest;

import com.whileytrue.hivecraft.HiveCraft;
import com.whileytrue.hivecraft.camera.Cameras;
import com.whileytrue.hivecraft.world.FirstStart;
import java.util.List;
import java.util.Optional;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The cameras (camera/Cameras): the three items, how they are crafted, put together, taken apart and made longer, and who starts with one. */
@GameTestHolder(HiveCraft.ID)
@PrefixGameTestTemplate(false)
public final class CameraTests {
    private CameraTests() {}

    private static Optional<RecipeHolder<CraftingRecipe>> recipe(GameTestHelper helper, CraftingInput input) {
        return helper.getLevel().getServer().getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, helper.getLevel());
    }

    private static ItemStack made(GameTestHelper helper, CraftingInput input) {
        return recipe(helper, input).map(found -> found.value().assemble(input, helper.getLevel().registryAccess())).orElse(ItemStack.EMPTY);
    }

    @GameTest(template = "empty")
    public static void aCameraAndAStickAreCraftedAndPutTogether(GameTestHelper helper) {
        ItemStack iron = new ItemStack(Items.IRON_INGOT), none = ItemStack.EMPTY;
        ItemStack camera = made(helper, CraftingInput.of(3, 3, List.of(iron, new ItemStack(Items.STONE_BUTTON), iron,
                new ItemStack(Items.GLASS_PANE), new ItemStack(Items.AMETHYST_SHARD), new ItemStack(Items.REDSTONE), iron, iron, iron)));
        helper.assertTrue(camera.is(Cameras.DIGITAL_CAMERA.get()), "iron, a button, a pane, an amethyst shard and redstone make a digital camera");
        ItemStack stick = made(helper, CraftingInput.of(3, 3, List.of(none, none, new ItemStack(Items.IRON_NUGGET),
                none, new ItemStack(Items.STICK), none, new ItemStack(Items.LEATHER), none, none)));
        helper.assertTrue(stick.is(Cameras.SELFIE_STICK.get()) && Cameras.length(stick) == 1 && Cameras.reach(stick) == 6, "a nugget, a stick and leather make a selfie stick, 6 blocks long");

        // a stick with two wooden sticks is one longer, up to three
        ItemStack rod = new ItemStack(Items.STICK);
        ItemStack longer = made(helper, CraftingInput.of(3, 1, List.of(stick, rod, rod)));
        helper.assertTrue(longer.is(Cameras.SELFIE_STICK.get()) && Cameras.length(longer) == 2 && Cameras.reach(longer) == 10, "two sticks make it longer: 10 blocks");
        ItemStack longest = made(helper, CraftingInput.of(3, 1, List.of(rod, longer, rod)));
        helper.assertTrue(Cameras.reach(longest) == 16, "and again: 16 blocks");
        helper.assertTrue(made(helper, CraftingInput.of(3, 1, List.of(longest, rod, rod))).isEmpty(), "and no longer than that");
        helper.assertTrue(made(helper, CraftingInput.of(2, 1, List.of(stick, rod))).isEmpty(), "one stick is not enough");

        // a camera and a stick make a selfie camera, as long as its stick; alone in a grid it comes apart again
        CraftingInput together = CraftingInput.of(2, 1, List.of(longer, camera));
        ItemStack selfie = made(helper, together);
        helper.assertTrue(selfie.is(Cameras.SELFIE_CAMERA.get()) && Cameras.length(selfie) == 2, "a camera on a stick is a selfie camera, as long as the stick");
        helper.assertTrue(Cameras.reach(made(helper, CraftingInput.of(3, 1, List.of(selfie, rod, rod)))) == 16, "a selfie camera's stick is made longer the same way");
        CraftingInput alone = CraftingInput.of(1, 1, List.of(selfie));
        helper.assertTrue(made(helper, alone).is(Cameras.DIGITAL_CAMERA.get()), "alone in a grid, the camera comes off");
        ItemStack left = recipe(helper, alone).orElseThrow().value().getRemainingItems(alone).get(0);
        helper.assertTrue(left.is(Cameras.SELFIE_STICK.get()) && Cameras.length(left) == 2, "and its stick is left in the grid, as long as it was");
        helper.assertTrue(made(helper, CraftingInput.of(2, 1, List.of(camera, camera))).isEmpty() && made(helper, CraftingInput.of(1, 1, List.of(camera))).isEmpty(),
                "a camera with no stick makes nothing");
        helper.assertTrue(selfie.getMaxStackSize() == 1 && Cameras.hasStick(selfie) && !Cameras.hasStick(camera), "each is one to a slot");
        helper.assertTrue(Cameras.furthest(camera) == Cameras.ARM && Cameras.furthest(selfie) == Cameras.ARM + 10, "a camera alone takes a selfie from arm's length, and one on a stick from the arm and the stick");
        helper.succeed();
    }

    /** A photo comes from a player's game in pieces, and is put together as it was (camera/Photos). */
    @GameTest(template = "empty")
    public static void aPhotoIsPutTogetherFromItsPieces(GameTestHelper helper) {
        java.util.UUID player = java.util.UUID.randomUUID();
        byte[] picture = new byte[com.whileytrue.hivecraft.net.PhotoPayload.PIECE * 2 + 700];
        new java.util.Random(7).nextBytes(picture);
        picture[0] = (byte) 0xFF;
        picture[1] = (byte) 0xD8;
        picture[2] = (byte) 0xFF;
        com.whileytrue.hivecraft.net.PhotoPayload[] pieces = com.whileytrue.hivecraft.net.PhotoPayload.pieces(picture, "First night & a creeper", "warm", true, true);
        helper.assertTrue(pieces.length == 3 && pieces[1].caption().isEmpty(), "a photo goes in pieces, what is said of it with the first");
        helper.assertTrue(com.whileytrue.hivecraft.camera.Photos.add(player, pieces[0]) == null && com.whileytrue.hivecraft.camera.Photos.add(player, pieces[1]) == null, "nothing is whole until the last piece");
        com.whileytrue.hivecraft.camera.Photos.Whole whole = com.whileytrue.hivecraft.camera.Photos.add(player, pieces[2]);
        helper.assertTrue(whole != null && java.util.Arrays.equals(whole.picture(), picture) && whole.caption().equals("First night & a creeper") && whole.filter().equals("warm") && whole.selfie() && whole.post(),
                "the pieces make the photo it was, with its caption and filter");
        helper.assertTrue("image/jpeg".equals(whole.type()), "a JPEG is known for one");
        helper.assertTrue(com.whileytrue.hivecraft.camera.Photos.path("Steve", whole).equals("/api/game/pairing/reel/Steve?caption=First%20night%20%26%20a%20creeper&filter=warm&selfie=true&post=true"),
                "and it is handed to the app with what is said of it");
        helper.assertTrue(new com.whileytrue.hivecraft.camera.Photos.Whole(new byte[] {1, 2, 3, 4}, "", "none", false, false).type() == null, "what is no picture is known for none");
        // a piece out of order drops the photo; so does a filter the mod does not know, and a photo in too many pieces
        com.whileytrue.hivecraft.camera.Photos.add(player, pieces[0]);
        helper.assertTrue(com.whileytrue.hivecraft.camera.Photos.add(player, pieces[2]) == null && com.whileytrue.hivecraft.camera.Photos.add(player, pieces[1]) == null, "a piece out of order drops the photo");
        helper.assertTrue(com.whileytrue.hivecraft.camera.Photos.add(player, new com.whileytrue.hivecraft.net.PhotoPayload(0, 1, "", "rainbow", false, false, new byte[] {1})) == null, "an unknown filter is dropped");
        helper.assertTrue(com.whileytrue.hivecraft.camera.Photos.add(player, new com.whileytrue.hivecraft.net.PhotoPayload(0, 500, "", "none", false, false, new byte[] {1})) == null, "and a photo in more pieces than 3 MB makes");
        // a clip is its frames in one file, and is known for one
        byte[] jpeg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1, 2, 3};
        byte[] file = com.whileytrue.hivecraft.camera.Clips.pack(List.of(jpeg, jpeg, jpeg), 10, 427, 240);
        helper.assertTrue(file.length == 11 + 3 * (4 + jpeg.length) && com.whileytrue.hivecraft.camera.Clips.frames(file) == 3, "a clip is a head and its frames, each with its length");
        helper.assertTrue(com.whileytrue.hivecraft.camera.Clips.frames(java.util.Arrays.copyOf(file, file.length - 1)) == -1 && com.whileytrue.hivecraft.camera.Clips.frames(jpeg) == -1,
                "one cut short is no clip, and nor is a photo");
        helper.assertTrue(com.whileytrue.hivecraft.camera.Clips.TYPE.equals(new com.whileytrue.hivecraft.camera.Photos.Whole(file, "", "none", false, false).type()), "the server knows a clip for one");
        com.whileytrue.hivecraft.camera.Photos.Whole small = com.whileytrue.hivecraft.camera.Photos.add(player, new com.whileytrue.hivecraft.net.PhotoPayload(0, 1, "", "none", false, false, new byte[] {1, 2, 3}));
        helper.assertTrue(small != null && small.picture().length == 3 && !small.post() && com.whileytrue.hivecraft.camera.Photos.path("Steve", small).endsWith("&selfie=false"), "a small photo is one piece");
        // the player is told how it went, from what the app answered
        java.util.function.BiFunction<String, Boolean, String> told = (answer, post) -> ((net.minecraft.network.chat.contents.TranslatableContents)
                com.whileytrue.hivecraft.camera.Photos.said(answer, post).getContents()).getKey();
        helper.assertTrue(told.apply("{\"status\":\"ok\",\"id\":4,\"posted\":false,\"why\":\"\"}", false).equals("hivecraft.camera.saved"), "a photo kept is said to be saved");
        helper.assertTrue(told.apply("{\"status\":\"ok\",\"id\":4,\"posted\":true,\"why\":\"\"}", true).equals("hivecraft.camera.posted"), "one posted, to be posted");
        helper.assertTrue(told.apply("{\"status\":\"ok\",\"id\":4,\"posted\":false,\"why\":\"Too many.\"}", true).equals("hivecraft.camera.not_posted"), "one kept and not posted says why");
        helper.assertTrue(told.apply(null, true).equals("hivecraft.camera.not_saved") && told.apply("nonsense", false).equals("hivecraft.camera.not_saved"), "and one the app did not take is said not to be saved");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aPlayerStartsWithASelfieCamera(GameTestHelper helper) {
        RandomSource random = RandomSource.create(1);
        for (String kit : new String[] {"standard", "generous", "quickstart"}) {
            helper.assertTrue(FirstStart.kit(kit, random).stream().filter(stack -> stack.is(Cameras.SELFIE_CAMERA.get())).count() == 1, "the " + kit + " kit has one selfie camera");
        }
        helper.assertTrue(FirstStart.kit("minimal", random).isEmpty(), "the minimal kit has nothing");
        helper.succeed();
    }
}
