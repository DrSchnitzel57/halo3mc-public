package dev.halo3mc.mind;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.halo3mc.HaloFiles;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Guns;
import dev.halo3mc.arms.Shots;
import dev.halo3mc.entity.HaloFactions;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/**
 * What somebody says, by Halo's own rules ({@code ai_dialogue_globals}): which words go with what just
 * happened, who of those around says them, how often, and who answers. Everybody has a voice of his own.
 */
public final class Speech {
    /** What is known about a word. */
    private record Word(String name, String parent, String priority, String most, float queue, float before, float after, float repeat,
                        float repeatAround, float weight, float skip, float skipPlayer, float skipFlood, String gesture, List<Answer> answers) { }

    private record Answer(String word, String who) { }

    /** When somebody says it. */
    private record Rule(String word, String speaker, String hostility, String causeActor, String cause, String subject, String subjectName,
                        String causeName, String behaviour, String attitude, String space, String damage, Set<String> flags, Set<String> conditions) { }

    private record Line(String word, int due, int expires, LivingEntity about) { }

    private static Map<String, Word> words;
    private static Map<String, List<Rule>> rules;
    private static float strikeLow = 3.5f;
    private static float strikeHigh = 7.0f;
    private static Boolean voiced;
    /** Somebody who listens in, for tests. */
    public static volatile BiConsumer<HaloMobEntity, String> ear;

    /** The last line anybody recited. */
    public static volatile String recited = "";

    private final Brain b;
    private final HaloMobEntity mob;
    private Map<String, String> lines;
    private String voice = "";
    private final Map<String, Integer> said = new HashMap<>();
    private Line next;
    private int busyUntil;
    private int nextStrike;
    private int nextCry;
    private int nextGesture;

    Speech(Brain b) {
        this.b = b;
        mob = b.mob;
    }

    static synchronized void clear() {
        words = null;
        rules = null;
        voiced = null;
    }

    private static String text(JsonObject o, String key) {
        return o.has(key) ? o.get(key).getAsString() : "";
    }

    private static float number(JsonObject o, String key) {
        return o.has(key) ? o.get(key).getAsFloat() : 0.0f;
    }

    private static Set<String> set(JsonObject o, String key) {
        Set<String> out = new HashSet<>();
        if (o.has(key)) {
            o.getAsJsonArray(key).forEach(e -> out.add(e.getAsString()));
        }
        return out;
    }

    private static synchronized void read() {
        if (words != null) {
            return;
        }
        Map<String, Word> w = new HashMap<>();
        Map<String, List<Rule>> r = new HashMap<>();
        JsonObject speech = Minds.get().speech;
        if (speech.has("words")) {
            for (Map.Entry<String, JsonElement> e : speech.getAsJsonObject("words").entrySet()) {
                JsonObject o = e.getValue().getAsJsonObject();
                List<Answer> answers = new ArrayList<>();
                for (JsonElement a : o.has("reponses") ? o.getAsJsonArray("reponses") : new JsonArray()) {
                    String word = text(a.getAsJsonObject(), "vocalization_name");
                    if (!word.isEmpty()) {
                        answers.add(new Answer(word, text(a.getAsJsonObject(), "response_type")));
                    }
                }
                w.put(e.getKey(), new Word(e.getKey(), text(o, "parent"), text(o, "priority"), text(o, "max_combat_status"),
                        number(o, "allowable_queue_delay"), number(o, "pre_voc_delay"), number(o, "post_voc_delay"), number(o, "repeat_delay"),
                        number(o, "sound_repetition_delay"), number(o, "weight"), number(o, "skip_fraction"), number(o, "player_skip_fraction"),
                        number(o, "flood_skip_fraction"), text(o, "animation_impulse"), answers));
            }
            for (JsonElement e : speech.getAsJsonArray("rules")) {
                JsonObject o = e.getAsJsonObject();
                r.computeIfAbsent(text(o, "dialogue_type"), t -> new ArrayList<>()).add(new Rule(text(o, "vocalization_name"), text(o, "speaker_type"),
                        text(o, "hostility"), text(o, "cause_actor_type"), text(o, "cause_type"), text(o, "subject_type"), text(o, "subject_ai_type_name"),
                        text(o, "cause_ai_type_name"), text(o, "speaker_behavior"), text(o, "attitude"), text(o, "spatial_relation"), text(o, "damage_type"),
                        set(o, "flags"), set(o, "conditions")));
            }
            strikeLow = speech.getAsJsonArray("strike").get(0).getAsFloat();
            strikeHigh = speech.getAsJsonArray("strike").get(1).getAsFloat();
        }
        rules = r;
        words = w;
    }

    // ------------------------------------------------------------------ voices

    /** Everybody keeps his voice. */
    private Map<String, String> lines() {
        if (lines == null) {
            lines = new HashMap<>();
            float all = 0.0f;
            for (float weight : b.mind.voices.values()) {
                all += weight;
            }
            UUID id = mob.getUUID();
            float roll = RandomSource.create(id.getLeastSignificantBits()).nextFloat() * all;
            for (Map.Entry<String, Float> e : b.mind.voices.entrySet()) {
                roll -= e.getValue();
                voice = e.getKey();
                if (roll < 0.0f) {
                    break;
                }
            }
            if (mob.guise().contains("marine_female")) {
                voice = "fem_marine" + (1 + Math.floorMod(id.getLeastSignificantBits(), 3L));
            }
            JsonObject own = Minds.get().voices.has(voice) ? Minds.get().voices.getAsJsonObject(voice) : new JsonObject();
            own.entrySet().forEach(e -> lines.put(e.getKey(), e.getValue().getAsString()));
        }
        return lines;
    }

    /** Somebody has another face now, and the voice that goes with it. */
    public void anew() {
        lines = null;
    }

    /** Halo's three letters for his voice, or "". */
    public String letters() {
        lines();
        JsonObject all = Minds.get().letters;
        return voice != null && all.has(voice) ? all.get(voice).getAsString() : "";
    }

    /** For so many ticks he has something to say that matters more than what comes to his mind; whoever stands by listens. */
    public void holds(int ticks) {
        next = null;
        busyUntil = Math.max(busyUntil, b.now() + ticks);
    }

    /** The word, or the plainer one it is a kind of, that this voice knows. */
    private String knows(String word) {
        for (int i = 0; i < 4 && !word.isEmpty(); i++) {
            if (lines().containsKey(word)) {
                return word;
            }
            Word w = words.get(word);
            word = w == null ? "" : w.parent;
        }
        return "";
    }

    // ------------------------------------------------------------------ what happens

    /** Spartans do their work without a word. */
    private boolean quiet() {
        return mob.faction() == dev.halo3mc.entity.HaloFactions.SPARTAN;
    }

    /** Something happened to this one, or he did something. */
    public void say(String event, net.minecraft.world.entity.Entity about) {
        happens(mob, event, about instanceof LivingEntity one ? one : null, "");
    }

    /**
     * Something happened: somebody who is near may have a word to say about it.
     *
     * @param subject whom it happened to, or who did it
     * @param cause   who had to do with it
     * @param damage  bullet, grenade, melee, vehicle, flame, or ""
     */
    public static void happens(LivingEntity subject, String event, LivingEntity cause, String damage) {
        if (!(subject.level() instanceof ServerLevel level) || Minds.get().empty()) {
            return;
        }
        read();
        List<Rule> list = rules.get(event);
        if (list == null) {
            return;
        }
        RandomSource random = subject.getRandom();
        Map<HaloMobEntity, List<Word>> can = new HashMap<>();
        for (Rule rule : list) {
            HaloMobEntity speaker = speaker(level, rule, subject, cause, random);
            if (speaker == null || speaker.brain().speech.quiet() || !speaker.isAlive() && speaker != subject || !fits(rule, speaker, subject, cause, damage)) {
                continue;
            }
            Speech s = speaker.brain().speech;
            Word w = words.get(rule.word);
            if (w == null || s.knows(rule.word).isEmpty() || !s.ready(w)) {
                continue;
            }
            can.computeIfAbsent(speaker, k -> new ArrayList<>()).add(w);
        }
        int spoken = 0;
        for (Map.Entry<HaloMobEntity, List<Word>> e : can.entrySet()) {
            // The more a word says about it, the sooner it is chosen: those come later in Halo's list.
            float all = 0.0f;
            boolean rare = dev.halo3mc.combat.Skulls.on(subject.level(), dev.halo3mc.combat.Skulls.Skull.IWHBYD);
            for (Word w : e.getValue()) {
                all += weight(w, rare);
            }
            float roll = random.nextFloat() * all;
            Word chosen = e.getValue().getLast();
            for (Word w : e.getValue()) {
                roll -= weight(w, rare);
                if (roll < 0.0f) {
                    chosen = w;
                    break;
                }
            }
            Speech s = e.getKey().brain().speech;
            float skip = cause instanceof HaloMobEntity c && c.team() == HaloFactions.Team.FLOOD ? chosen.skipFlood
                    : cause instanceof Player || subject instanceof Player ? chosen.skipPlayer : chosen.skip;
            if (!rare && random.nextFloat() < skip) {
                s.said.put(chosen.name, s.b.now());
                continue;
            }
            s.plan(chosen, cause == e.getKey() ? subject : cause);
            if (++spoken >= 2) {
                return;
            }
        }
    }

    /** How readily something is said; what is hardly ever said comes first when that skull is on. */
    private static float weight(Word w, boolean rare) {
        float own = Math.max(0.1f, w.weight);
        return rare ? 1.0f / own : own;
    }

    private static HaloMobEntity speaker(ServerLevel level, Rule rule, LivingEntity subject, LivingEntity cause, RandomSource random) {
        return switch (rule.speaker) {
            case "subject" -> subject instanceof HaloMobEntity m ? m : null;
            case "cause" -> cause instanceof HaloMobEntity m ? m : null;
            case "enemy" -> near(level, subject, false, random);
            case "leader" -> subject instanceof HaloMobEntity m ? m.brain().leader() : null;
            case "vehicle" -> subject.getVehicle() instanceof HaloVehicleEntity v
                    ? v.getPassengers().stream().filter(p -> p != subject && p instanceof HaloMobEntity).map(p -> (HaloMobEntity) p).findFirst().orElse(null) : null;
            default -> near(level, subject, true, random);
        };
    }

    /** Somebody on his side, or against him, who is close enough to see it. */
    private static HaloMobEntity near(ServerLevel level, LivingEntity who, boolean friend, RandomSource random) {
        List<HaloMobEntity> out = new ArrayList<>();
        for (LivingEntity e : Field.of(level).fighters()) {
            if (e != who && e instanceof HaloMobEntity m && m.isAlive() && m.distanceToSqr(who) < 30.0 * 30.0) {
                boolean on = who instanceof HaloMobEntity w ? m.sides(w) : who instanceof Player p && !m.foe(p) && m.team() == HaloFactions.Team.UNSC;
                if (on == friend && (friend || m.foe(who) || !who.isAlive())) {
                    out.add(m);
                }
            }
        }
        return out.isEmpty() ? null : out.get(random.nextInt(out.size()));
    }

    private static boolean fits(Rule rule, HaloMobEntity speaker, LivingEntity subject, LivingEntity cause, String damage) {
        Brain mind = speaker.brain();
        if (!rule.damage.isEmpty() && !rule.damage.equals(damage)) {
            return false;
        }
        if (!rule.hostility.isEmpty() && cause != null && subject != cause) {
            boolean friends = subject instanceof HaloMobEntity a && (cause instanceof HaloMobEntity c && a.sides(c) || cause instanceof Player p && !a.foe(p));
            if (rule.hostility.equals("traitor")) {
                return cause instanceof Player && subject instanceof HaloMobEntity t && t.team() == HaloFactions.Team.UNSC && type(rule.cause, cause);
            }
            if (rule.hostility.equals("enemy") == friends) {
                return false;
            }
        }
        if (!type(rule.cause, cause) || !type(rule.subject, subject) || !named(rule.causeName, cause) || !named(rule.subjectName, subject)) {
            return false;
        }
        if (!rule.causeActor.isEmpty() && !(cause instanceof HaloMobEntity c && c.brain().mind.general.type().equals(rule.causeActor))) {
            return false;
        }
        if (!rule.attitude.equals("normal") && !rule.attitude.isEmpty() && !rule.attitude.equals(mind.attitude.name().toLowerCase(java.util.Locale.ROOT))) {
            return false;
        }
        if (cause != null) {
            double far = cause.distanceTo(subject);
            double up = cause.getY() - speaker.getY();
            boolean right = switch (rule.space) {
                case "far" -> far > 24.0;
                case "near" -> far < 12.0;
                case "very_near" -> far < 5.0;
                case "above" -> up > 5.0;
                case "below" -> up < -5.0;
                default -> true;
            };
            if (!right) {
                return false;
            }
        }
        for (String flag : rule.flags) {
            boolean right = switch (flag) {
                case "cause_visible" -> cause != null && (mind.known(cause) != null && mind.known(cause).seen || speaker.hasLineOfSight(cause));
                case "subject_visible" -> speaker == subject || speaker.hasLineOfSight(subject);
                case "cause_is_speaker_s_target" -> cause != null && mind.target != null && mind.target.who == cause;
                case "subject_is_speaker_s_target" -> mind.target != null && mind.target.who == subject;
                case "cause_is_player_or_speaker_is_player_ally" -> cause instanceof Player || speaker.team() == HaloFactions.Team.UNSC;
                case "cause_is_infantry" -> cause != null && cause.getVehicle() == null;
                case "subject_is_infantry", "speaker_is_infantry" -> subject.getVehicle() == null;
                case "friends_present" -> !Field.of((ServerLevel) speaker.level()).friends(speaker, 24.0).isEmpty();
                default -> true;
            };
            if (!right) {
                return false;
            }
        }
        boolean does = switch (rule.behaviour) {
            case "shoot" -> mind.gun() != null && mind.gun().bursting();
            case "engage" -> mind.doing().equals("fight") || mind.doing().equals("presearch") || mind.doing().equals("charge");
            case "search" -> mind.doing().equals("search") || mind.doing().equals("uncover");
            case "cover" -> mind.doing().equals("cover");
            case "retreat" -> mind.doing().equals("retreat");
            case "follow" -> mind.doing().equals("follow");
            case "combat", "clump_combat" -> mind.status() == Brain.Status.FIGHT;
            case "clump_idle" -> mind.status() == Brain.Status.IDLE;
            case "fought_brutes" -> speaker.fought("brute");
            case "fought_flood" -> speaker.fought("combat_form");
            default -> true;
        };
        return does && (rule.conditions.isEmpty() || rule.conditions.contains(switch (mind.status()) {
            case IDLE -> "idle";
            case ALERT -> "alert";
            case SEARCH -> "certain_orphan";
            case FIGHT -> mind.target != null && mind.target.seen ? "clear_los_enemy" : "certain_orphan";
        }));
    }

    private static boolean type(String wanted, LivingEntity who) {
        if (wanted.isEmpty()) {
            return true;
        }
        if (who == null) {
            return false;
        }
        return switch (wanted) {
            case "player" -> who instanceof Player;
            case "player_masterchief" -> who instanceof Player;
            case "player_dervish" -> false;
            case "actor" -> who instanceof HaloMobEntity;
            case "actor_or_player" -> who instanceof HaloMobEntity || who instanceof Player;
            case "majorly_scary" -> !(who instanceof Player) && Brain.scariness(who) >= 15.0f;
            case "player_empty_vehicle" -> who instanceof Player && who.getVehicle() instanceof HaloVehicleEntity v && v.getPassengers().size() < 2;
            case "unit_in_turret", "turret" -> who.getVehicle() instanceof HaloVehicleEntity v && v.vehicleId().contains("turret");
            case "postcombat", "postcombat_won" -> who instanceof HaloMobEntity m && m.brain().status() == Brain.Status.ALERT;
            case "unit_in_vehicle", "vehicle" -> who.getVehicle() instanceof HaloVehicleEntity;
            case "driver" -> who.getVehicle() instanceof HaloVehicleEntity v && v.getControllingPassenger() == who;
            case "gunner" -> who.getVehicle() instanceof HaloVehicleEntity v && v.getControllingPassenger() != who;
            case "last_man_in_vehicle" -> who.getVehicle() instanceof HaloVehicleEntity v && v.getPassengers().size() <= 1;
            case "flood" -> who instanceof HaloMobEntity m && m.team() == HaloFactions.Team.FLOOD;
            case "pureform" -> who instanceof HaloMobEntity m && m.brain().mind.general.type().startsWith("pure_form");
            case "stealth" -> who.isInvisible();
            default -> false;
        };
    }

    private static boolean named(String wanted, LivingEntity who) {
        if (wanted.isEmpty()) {
            return true;
        }
        if (who == null) {
            return false;
        }
        if (who.getVehicle() instanceof HaloVehicleEntity v && v.vehicleId().contains(wanted)) {
            return true;
        }
        Arms.Weapon held = who instanceof HaloMobEntity m ? m.gun() == null ? null : m.gun().def : Guns.of(who.getMainHandItem());
        String path = held == null ? who instanceof HaloMobEntity m && !m.weaponId().isEmpty() ? m.weaponId() : "" : held.path;
        return switch (wanted) {
            case "sniper" -> path.contains("sniper") || path.contains("beam_rifle");
            case "hammer" -> path.contains("hammer");
            default -> false;
        };
    }

    // ------------------------------------------------------------------ speaking

    private boolean ready(Word w) {
        int last = said.getOrDefault(w.name, -100000);
        if (b.now() - last < w.repeat * 20.0f) {
            return false;
        }
        return b.status() != Brain.Status.FIGHT || !w.most.equals("active");
    }

    private void plan(Word w, LivingEntity about) {
        int now = b.now();
        if (next != null && rank(next.word) > rank(w.name)) {
            return;
        }
        next = new Line(w.name, now + Math.round(w.before * 20.0f), now + Math.round((w.before + Math.max(0.5f, w.queue)) * 20.0f), about);
    }

    private static int rank(String word) {
        Word w = words.get(word);
        return w == null ? 0 : switch (w.priority) {
            case "scream" -> 4;
            case "warn" -> 3;
            case "react" -> 2;
            case "combat" -> 1;
            default -> 0;
        };
    }

    /** A cry that nothing holds back: pain, death, the effort of a blow. */
    public void cry(String... wanted) {
        if (Minds.get().empty() || quiet()) {
            return;
        }
        read();
        boolean dies = wanted[0].startsWith("dth");
        if (b.now() < nextCry && !dies) {
            return;
        }
        for (String word : wanted) {
            String known = knows(word);
            if (!known.isEmpty()) {
                nextCry = b.now() + 12;
                next = null;
                speak(known);
                return;
            }
        }
    }

    void tick(ServerLevel level) {
        if (Minds.get().empty()) {
            return;
        }
        int now = b.now();
        if (next != null && now >= next.due) {
            Line line = next;
            if (now > line.expires) {
                next = null;
            } else if (now >= busyUntil && hushed(level) == null) {
                next = null;
                said.put(line.word, now);
                Word w = words.get(line.word);
                speak(knows(line.word));
                if (w != null) {
                    gesture(w.gesture);
                    answer(level, w, line.about);
                    busyUntil += Math.round(w.after * 20.0f);
                }
            }
        }
        if (b.target != null && b.target.seen && now >= nextStrike) {
            boolean first = nextStrike == 0;
            nextStrike = now + Math.round((strikeLow + mob.getRandom().nextFloat() * (strikeHigh - strikeLow)) * 20.0f) * 2;
            if (!first) {
                say("strike", b.target.who);
            }
        }
    }

    /** Whoever talks near him; he waits until that one is done. */
    private HaloMobEntity hushed(ServerLevel level) {
        for (HaloMobEntity f : Field.of(level).friends(mob, 18.0)) {
            if (f.brain().speech.busyUntil > f.tickCount) {
                return f;
            }
        }
        return null;
    }

    private void gesture(String what) {
        if (!what.isEmpty() && !mob.busyHands() && !mob.busy() && !mob.isPassenger() && b.danger < 4.0f && b.now() >= nextGesture) {
            nextGesture = b.now() + 240;
            mob.perform(false, null, what, "point");
        }
    }

    private void answer(ServerLevel level, Word w, LivingEntity about) {
        for (Answer a : w.answers) {
            List<HaloMobEntity> near = Field.of(level).friends(mob, 24.0);
            if (a.who.equals("enemy")) {
                near = about instanceof HaloMobEntity e && e.isAlive() ? List.of(e) : List.of();
            }
            for (HaloMobEntity f : near) {
                Speech s = f.brain().speech;
                Word reply = words.get(a.word);
                if (reply != null && !s.knows(a.word).isEmpty() && s.ready(reply)) {
                    s.next = new Line(a.word, f.tickCount + 24, f.tickCount + 100, about);
                    return;
                }
            }
        }
    }

    private void speak(String word) {
        String sound = lines().get(word);
        busyUntil = b.now() + 30;
        BiConsumer<HaloMobEntity, String> listener = ear;
        if (listener != null) {
            listener.accept(mob, word);
        }
        if (sound == null) {
            return;
        }
        if (voiced()) {
            Shots.of((ServerLevel) mob.level()).heard(sound, mob.getEyePosition());
        }
    }

    /** Whether the voices have been taken out of the game itself; the kit alone has none. */
    private static boolean voiced() {
        if (voiced == null) {
            try {
                voiced = HaloFiles.read("sounds/sound/dialog/combat/grunt1/20_cry/dth.hks") != null;
            } catch (IOException e) {
                voiced = false;
            }
        }
        return voiced;
    }

    /** A cry in one of the voices, from somebody who has no mind of his own to speak with: a player. */
    public static void cry(net.minecraft.world.entity.LivingEntity who, String voice, String word) {
        JsonObject voices = Minds.get().voices;
        if (voiced() && who.level() instanceof ServerLevel level && voices != null && voices.has(voice) && voices.getAsJsonObject(voice).has(word)) {
            Shots.of(level).heard(voices.getAsJsonObject(voice).get(word).getAsString(), who.getEyePosition());
        }
    }
}
