package dev.halo3mc.client.frontier;

import dev.halo3mc.client.hud.HudFrontier;
import dev.halo3mc.client.hud.HudWords;
import dev.halo3mc.client.menu.Picker;
import dev.halo3mc.client.sound.HaloSound;
import dev.halo3mc.frontier.FrontierNet;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

/** The player's side of the places out in the world: what he is told about them, and what he asks for. */
public final class FrontierClient {
    private static final String SAYS = "sound/dialog/multiplayer_en/";
    private static FrontierNet.Places places = new FrontierNet.Places("", 0L, List.of());

    private FrontierClient() {
    }

    public static void init() {
        ClientPlayNetworking.registerGlobalReceiver(FrontierNet.News.TYPE, (news, context) -> happens(news));
        ClientPlayNetworking.registerGlobalReceiver(dev.halo3mc.story.Goal.TYPE, (goal, context) -> HudFrontier.goal(goal.says()));
        ClientPlayNetworking.registerGlobalReceiver(FrontierNet.Taking.TYPE, (taking, context) -> HudFrontier.taking(taking));
        ClientPlayNetworking.registerGlobalReceiver(FrontierNet.Foe.TYPE, (foe, context) -> HudFrontier.foe(foe));
        ClientPlayNetworking.registerGlobalReceiver(FrontierNet.Places.TYPE, (all, context) -> {
            if (all.open().startsWith("stake ")) {
                dev.halo3mc.client.forge.StakeList.open(Integer.parseInt(all.open().substring(6)));
                return;
            }
            places = all;
            if (!all.open().isEmpty()) {
                Places.open(all.open());
            }
        });
        dev.halo3mc.client.Farewell.when(handler -> {
            places = new FrontierNet.Places("", 0L, List.of());
            HudFrontier.clear();
        });
    }

    static FrontierNet.Places places() {
        return places;
    }

    public static void ask(String what, long key, String which) {
        if (ClientPlayNetworking.canSend(FrontierNet.Ask.TYPE)) {
            ClientPlayNetworking.send(new FrontierNet.Ask(what, key, which));
        }
    }

    private static void happens(FrontierNet.News n) {
        String at = n.where();
        switch (n.what()) {
            case "sound" -> {
                if (at.equals("search")) {
                    HaloSound.ui("sound/game_sfx/multiplayer/pickup_health");
                }
            }
            case "found" -> {
                HudFrontier.title(at, switch (n.kind()) {
                    case "wreck" -> "Survivors are holding out against the Covenant";
                    case "hulk" -> "Something is still moving in there";
                    case "drop" -> "Supplies from orbit";
                    case "nest" -> "Burst every sack, and leave nothing alive";
                    case "battery" -> "Covenant anti-aircraft gun";
                    default -> at.startsWith("Outpost") ? "Held by the UNSC" : "Clear it out and it is ours";
                });
            }
            case "captured" -> {
                HudFrontier.title(at + " is ours", "Marines are on their way");
                HaloSound.ui(SAYS + "territories/territory_captured");
            }
            case "lost" -> {
                HudFrontier.title(at + " has fallen", "The Covenant hold it again");
                HaloSound.ui(SAYS + "territories/territory_lost");
            }
            case "cleared" -> HudFrontier.title(at, "Nobody left");
            case "burnt" -> {
                HudFrontier.title(at, "Nothing will grow here any more");
                HaloSound.ui(SAYS + "misc/perfection");
            }
            case "rescued" -> HudFrontier.title(at, "The survivors are with you");
            case "attack" -> {
                HudFrontier.title(at + " is under attack", "Covenant dropships inbound");
                HaloSound.ui(SAYS + "capture_the_flag/defense");
            }
            case "held" -> {
                HudFrontier.title(at + " has held", "The base has been reinforced");
                HaloSound.ui(SAYS + "misc/perfection");
            }
            case "leader" -> {
                HudFrontier.title(at.split("\n")[0], at.split("\n")[1] + ", with something nobody else has");
            }
            case "hook" -> HudWords.news("Your grappling hook is better now: " + at + ".");
            case "leader_known" -> HudWords.news(at.split("\n")[0] + " has been found: " + n.kind() + " is on your map.");
            case "leader_down" -> {
                HudFrontier.title(at.split("\n")[0] + " is dead", n.kind().isEmpty() ? "" : "He had the " + n.kind());
                HaloSound.ui(SAYS + "misc/perfection");
            }
            case "stronger" -> {
                HudFrontier.title(at + " is stronger", "More guns on the rack, more to call for");
                HaloSound.ui(SAYS + "misc/perfection");
            }
            case "supplied" -> HaloSound.ui("sound/game_sfx/multiplayer/pickup_health");
            case "scarab" -> HudFrontier.title("Scarab inbound", "It is coming down near " + at);
            case "scarab_taken" -> HudFrontier.title("The Scarab is yours", "Its head fires where you look, the gun on its back by itself");
            case "scarab_down" -> HudFrontier.title("Scarab destroyed", "Every base around here is better off for it");
            case "raid" -> {
                HudFrontier.title("The Covenant are at the village", "Help is on its way");
                HaloSound.ui(SAYS + "capture_the_flag/defense");
            }
            case "raid_over" -> HudFrontier.title("The village is safe", "They will not forget who stood by them");
            case "raid_lost" -> HudFrontier.title("The village is lost", "Nobody is left there");
            case "ammo" -> {
                HudWords.news("Resupplied.");
                HaloSound.ui("sound/game_sfx/multiplayer/pickup_health");
            }
            default -> {
                HudWords.news(switch (n.what()) {
                    case "recorder_1", "recorder_2", "recorder_3", "recorder_4", "recorder_5", "recorder_6" -> "Recorder " + n.what().substring(9) + " of 6";
                    case "ammo_wait", "gun_wait" -> "Give them a moment to restock.";
                    case "rest_day" -> "You can rest when it gets dark.";
                    case "rest_foes" -> "Not while there are enemies around.";
                    case "rest_others" -> "Waiting for the others to lie down.";
                    case "called" -> "Pelican inbound.";
                    case "call_nowhere" -> "You have to be at a base for that.";
                    case "call_orders" -> "No orders left for that. More come every day.";
                    case "call_hot" -> "The landing zone is too hot for that.";
                    case "call_zone" -> "There is no room here for a Pelican to set down.";
                    case "supply_full" -> "This base has all it can use.";
                    case "supply_none", "supply_nowhere" -> "Nothing to hand over.";
                    case "travel_nowhere" -> "That is not one of our bases.";
                    case "travel_riding" -> "Get out first.";
                    case "travel_far" -> "Not from here.";
                    case "travel_danger" -> "Not with the enemy this close.";
                    case "travel_blocked" -> "There is no safe ground there.";
                    case "forge_room" -> "There is no room for that here.";
                    case "arrived" -> at;
                    case "home" -> "You will come back at " + at + ".";
                    case "home_off" -> "You will come back where you slept.";
                    default -> "";
                });
                if (n.what().contains("_wait") || n.what().startsWith("call_") || n.what().startsWith("travel_") || n.what().startsWith("supply_") || n.what().equals("forge_room")) {
                    Picker.sound("error sound");
                }
            }
        }
    }
}
