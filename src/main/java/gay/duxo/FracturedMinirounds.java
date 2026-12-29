package gay.duxo.miniround;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class FracturedMinirounds implements ModInitializer {
	/** The Fabric mod id (fabric.mod.json). */
	public static final String MOD_ID = "frct-mini";
	/** Namespace used for resource-pack content, e.g. miniround:sound_test */
	public static final String NAMESPACE = "miniround";

	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
	public static final ShopData SHOP = new ShopData();
	public static final BountyData BOUNTIES = new BountyData();
	public static final KitData KITS = new KitData();
	public static final RulesData RULES = new RulesData();

	@Override
	public void onInitialize() {
		MiniroundConfig.load();
		ServerLifecycleEvents.SERVER_STARTED.register(SHOP::load);
		ServerLifecycleEvents.SERVER_STARTED.register(server -> BOUNTIES.load());
		ServerLifecycleEvents.SERVER_STARTED.register(KITS::load);
		ServerLifecycleEvents.SERVER_STARTED.register(RULES::load);
		ServerLifecycleEvents.SERVER_STOPPING.register(RULES::save);
		ServerLifecycleEvents.SERVER_STARTED.register(Multipliers::load);
		ServerLifecycleEvents.SERVER_STOPPING.register(Multipliers::save);
		ServerLifecycleEvents.SERVER_STOPPING.register(KITS::save);
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> KitManager.onJoin(handler.getPlayer()));
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> BuildComp.onJoin(handler.getPlayer()));
		ServerTickEvents.END_SERVER_TICK.register(KitManager::tick);
		ServerTickEvents.END_SERVER_TICK.register(KitEditor::tick);
		ServerLifecycleEvents.SERVER_STOPPING.register(SHOP::save);
		CommandRegistrationCallback.EVENT.register(MiniroundCommands::register);
		ServerTickEvents.END_SERVER_TICK.register(CoinAnimator::tick);
		ServerTickEvents.END_SERVER_TICK.register(FinalDeath::tick);
		ServerTickEvents.END_SERVER_TICK.register(WinSequence::tick);
		ServerTickEvents.END_SERVER_TICK.register(WinFinish::tick);
		// the mace limit must run BEFORE the final-death freeze: if it cancels a death, the freeze is skipped
		ServerLivingEntityEvents.ALLOW_DEATH.register(MaceLimiter::allowDeath);
		ServerLivingEntityEvents.ALLOW_DEATH.register(FinalDeath::allowDeath);
		ServerLivingEntityEvents.ALLOW_DAMAGE.register(ExplosionImmunity::allowDamage);
		ServerLivingEntityEvents.ALLOW_DAMAGE.register(MaceLimiter::allowDamage);
		ServerLivingEntityEvents.AFTER_DAMAGE.register(MaceLimiter::afterDamage);
		AttackEntityCallback.EVENT.register(MaceLimiter::onAttack);
		UseItemCallback.EVENT.register(RespawnStar::onUse);
		ServerTickEvents.END_SERVER_TICK.register(ReviveManager::tick);
		ServerTickEvents.END_SERVER_TICK.register(BuildComp::tick);
		ServerTickEvents.END_SERVER_TICK.register(LivesTeams::tick);
		ServerLivingEntityEvents.AFTER_DEATH.register(LivesTeams::onDeath);
		ServerTickEvents.END_SERVER_TICK.register(MaceLimiter::tick);
		ServerLifecycleEvents.SERVER_STARTED.register(MaceLimiter::load);
		ServerLifecycleEvents.SERVER_STOPPING.register(WinSequence::cancel);
		ServerLivingEntityEvents.AFTER_DEATH.register(Rewards::onDeath);
		ServerLivingEntityEvents.AFTER_DEATH.register(FinalDeath::afterDeath);
		ServerLivingEntityEvents.AFTER_DAMAGE.register(Killers::onDamage);
		ServerLivingEntityEvents.AFTER_DEATH.register(Killers::clear); // keep last
		LOGGER.info("Fractured Minirounds loaded (server-side)");
	}
}