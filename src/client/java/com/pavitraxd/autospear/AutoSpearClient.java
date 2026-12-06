package com.pavitraxd.autospear;

import com.mojang.blaze3d.platform.InputConstants;
import com.pavitraxd.autospear.mixin.InventoryAccessor;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
// 26.1 rename: KeyBindingHelper -> KeyMappingHelper, package keybinding.v1 -> keymapping.v1
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
// 26.1: ResourceLocation was renamed to Identifier, moved to net.minecraft.resources
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;

import java.util.Map;
import java.util.Set;

/**
 * 26.2 — visible swap + spear-cooldown bypass.
 *
 * How the spear cooldown actually works (verified against the 26.2 game code):
 * - Spear attacks (STAB) are gated by the item's MINIMUM_ATTACK_CHARGE component:
 *   client-side in Minecraft.startAttack() via player.cannotAttackWithItem(stack, 0),
 *   server-side in the STAB handler via player.cannotAttackWithItem(stack, 5).
 * - The charge meter (attackStrengthTicker) resets to 0 in Player.tick() whenever
 *   the main-hand ITEM TYPE changes — i.e. the tick AFTER a hotbar swap.
 *
 * So the swap and the attack MUST happen in the same tick:
 * - Client: this code runs at END_CLIENT_TICK, after Player.tick already ran this
 *   tick, so the meter is still charged from before the swap → cannotAttackWithItem
 *   passes → the STAB is sent.
 * - Server: the whole batch (SetCarriedItem(spear) → STAB → Swing → SetCarriedItem(back))
 *   is processed before the server's ServerPlayer.tick item-change detection, so the
 *   STAB is validated against the still-charged meter. The server never "holds" the
 *   spear across a tick boundary, so its charge requirement never applies.
 * - Delaying the attack even 1 tick lets both sides reset the meter → no attack.
 *   (That is exactly why the delayed version "swapped but didn't attack".)
 *
 * Visibility: the spear is selected first (hotbar + held item update instantly),
 * the attack fires the same tick, and the spear stays in hand for a short,
 * GUI-configurable delay (swap-back delay, 0–15 ticks) so the swap and swing are
 * clearly visible before swapping back. This does not weaken the bypass — the
 * meter is reset by the stab itself either way.
 *
 * 26.3 input changes (GLFW removed in favour of SDL):
 * - No more org.lwjgl.glfw.GLFW constants — default keys come from InputConstants.
 * - The secondary toggle key is a real registered KeyMapping now (instead of a raw
 *   key code polled with InputConstants.isKeyDown, which is gone). It is persisted
 *   in vanilla's options.txt like any other keybind; the autospear.properties
 *   toggle_key value is applied once at startup so 26.2 configs keep working.
 */

public class AutoSpearClient implements ClientModInitializer {

	public static final String MOD_ID = "autospear";

	private static AutoSpearConfig config;
	private static KeyMapping triggerKey;
	private static KeyMapping openGuiKey;
	private static KeyMapping toggleKey;
	// 26.2: the key category must be registered exactly ONCE — registering it
	// twice throws "Category 'autospear:autospear' is already registered".
	private static KeyMapping.Category keyCategory;

	private static final Set<String> SPEAR_IDS = Set.of(
			"minecraft:wooden_spear",
			"minecraft:stone_spear",
			"minecraft:copper_spear",
			"minecraft:iron_spear",
			"minecraft:golden_spear",
			"minecraft:diamond_spear",
			"minecraft:netherite_spear"
	);

	// ---- Visible swap sequence state ----
	private static final int STATE_IDLE = 0;
	private static final int STATE_ATTACKED = 1; // stab sent, spear still visibly in hand

	private static int state = STATE_IDLE;
	private static int delayTicks = 0;
	private static int spearSlot = -1;
	private static int originalSlot = -1;

	@Override
	public void onInitializeClient() {
		config = AutoSpearConfig.load();

		// 26.1 rename: KeyMappingHelper.registerKeyMapping (was KeyBindingHelper.registerKeyBinding)
		keyCategory = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("autospear", "autospear"));
		// 26.3: GLFW is gone (SDL backend) — default keys come from InputConstants.
		triggerKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.autospear.trigger",
				InputConstants.KEY_R,
				keyCategory
		));
		// Same pattern as Shield Braker: dedicated key opens the config GUI.
		openGuiKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.autospear.open",
				InputConstants.Type.KEYBOARD,
				InputConstants.KEY_J,
				keyCategory
		));
		// 26.3: secondary toggle key is a normal registered KeyMapping (SDL-safe),
		// with the stored config value applied as its initial binding.
		toggleKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.autospear.toggle",
				config.getToggleKeyCode() > 0 ? config.getToggleKeyCode() : -1,
				keyCategory
		));
		ClientTickEvents.END_CLIENT_TICK.register(AutoSpearClient::onClientTick);
	}

	/** Rebind the toggle key from a keyboard key code (config GUI + startup migration). */
	public static void applyToggleKeyBinding(int keyCode) {
		config.setToggleKeyCode(keyCode);
		toggleKey.setKey(keyCode > 0
				? InputConstants.Type.KEYBOARD.getOrCreate(keyCode)
				: InputConstants.UNKNOWN);
	}

	public static AutoSpearConfig config() { return config; }
	public static KeyMapping openGuiKey() { return openGuiKey; }

	public static void setEnabled(boolean enabled) {
		if (config.isEnabled() == enabled) return;
		if (!enabled) resetSequence();
		config.setEnabled(enabled);
		config.save();
	}

	private static void onClientTick(Minecraft client) {
		// Open config GUI (works even when the mod is toggled off).
		if (client.gui.screen() == null && openGuiKey.consumeClick()) {
			client.gui.setScreen(new AutoSpearScreen());
			return;
		}

		// Secondary toggle key (26.3: a real KeyMapping now — consumeClick gives
		// one edge per press, replacing the old isKeyDown polling).
		if (client.gui.screen() == null && toggleKey.consumeClick()) {
			setEnabled(!config.isEnabled());
		}

		tick(client);
	}

	private static void tick(Minecraft client) {
		if (client.player == null || client.level == null) {
			// Left the world / respawned mid-sequence — reset everything so a
			// stale swap-back can't fire after rejoining.
			resetSequence();
			return;
		}

		if (client.player.isDeadOrDying()) {
			// Don't run swap-backs while dead; respawn resets selection anyway.
			resetSequence();
			return;
		}

		if (!config.isEnabled()) return;

		if (triggerKey.consumeClick()) {
			if (state == STATE_IDLE) {
				beginSpearSequence(client);
				return;
			}
		}

		if (state == STATE_IDLE) return;

		// Spear is visibly in hand after the stab — count down, then swap back.
		if (delayTicks > 0) {
			delayTicks--;
			return;
		}

		// Swap back to the original slot (visible, synced to the server).
		setSelectedSlot(client, originalSlot);
		resetSequence();
	}

	private static void beginSpearSequence(Minecraft client) {
		int slot = findLungeSpearSlot(client);
		if (slot == -1) {
			client.player.sendSystemMessage(
					Component.literal("\u00a7c[AutoSpear] No Lunge Spear found in hotbar.")
			);
			return;
		}

		Inventory inventory = client.player.getInventory();
		InventoryAccessor accessor = (InventoryAccessor) inventory;
		int currentSlot = accessor.getSelected();

		if (slot == currentSlot) {
			// Already holding the spear — just attack normally (full charge
			// requirement applies, no swap trick needed).
			client.startAttack();
			return;
		}

		originalSlot = currentSlot;
		spearSlot = slot;

		// Step 1 (SAME TICK): swap to the spear. The client hotbar and held-item
		// model update instantly, and SetCarriedItem is sent in this tick's batch.
		setSelectedSlot(client, spearSlot);

		// Step 2 (SAME TICK): attack. The charge meter has NOT been reset yet —
		// Player.tick only detects the item change next tick — so the spear's
		// MINIMUM_ATTACK_CHARGE gate passes and the STAB goes out in the same
		// packet batch. This is the spear-cooldown bypass.
		boolean attacked = client.startAttack();
		if (!attacked) {
			// Nothing was sent (no target / meter uncharged / hands busy) —
			// swap back immediately so nothing looks off.
			setSelectedSlot(client, originalSlot);
			resetSequence();
			return;
		}

		// Step 3: keep the spear visibly in hand while the swing plays,
		// then swap back to the original slot. Delay is configurable in the GUI.
		state = STATE_ATTACKED;
		delayTicks = config.getSwapBackDelayTicks();
	}

	/**
	 * 26.2: set the carried item like a real player selecting a hotbar slot.
	 * Writes the selected slot and forces the client to sync it — this is what
	 * makes the swap visible on the client (and seen by the server).
	 */
	private static void setSelectedSlot(Minecraft client, int slot) {
		Inventory inventory = client.player.getInventory();
		InventoryAccessor accessor = (InventoryAccessor) inventory;
		if (accessor.getSelected() == slot) return;
		accessor.setSelected(slot);
		client.gameMode.ensureHasSentCarriedItem();
	}

	private static void resetSequence() {
		state = STATE_IDLE;
		delayTicks = 0;
		spearSlot = -1;
		originalSlot = -1;
	}

	private static int findLungeSpearSlot(Minecraft client) {
		Inventory inventory = client.player.getInventory();
		for (int slot = 0; slot <= 8; slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (isSpearWithLunge(stack)) return slot;
		}
		return -1;
	}

	private static boolean isSpearWithLunge(ItemStack stack) {
		if (stack.isEmpty()) return false;

		Identifier itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
		if (itemId == null || !SPEAR_IDS.contains(itemId.toString())) return false;

		ItemEnchantments enchantments = stack.getEnchantments();
		if (enchantments.isEmpty()) return false;

		for (Map.Entry<Holder<Enchantment>, Integer> entry : enchantments.entrySet()) {
			var keyOpt = entry.getKey().unwrapKey();
			// 26.1 rename: ResourceKey.location() -> ResourceKey.identifier()
			if (keyOpt.isPresent() && keyOpt.get().identifier().getPath().equals("lunge")) {
				return true;
			}
		}
		return false;
	}
}