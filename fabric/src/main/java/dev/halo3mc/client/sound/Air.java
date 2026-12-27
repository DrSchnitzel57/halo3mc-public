package dev.halo3mc.client.sound;

import com.google.gson.JsonObject;
import dev.halo3mc.mind.Mood;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.valueproviders.ConstantFloat;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * The air of a place. Every biome sounds like the level of Halo's that is most like it: its wind, its birds and insects
 * by day and by night, what is left of them under a roof, its caves, its rain. One turns into the other as the player
 * walks, and somebody who shuts the door hears the weather go quiet.
 */
public final class Air {
    private static final String S = "sound/levels/";
    /** Speakers behind the listener are folded into the two in front this much quieter. */
    private static final float REAR = -9.0f;

    /**
     * What a kind of land sounds like.
     *
     * @param day   in the open by day
     * @param night and by night
     * @param in    under a roof
     * @param echo  Halo's echo for the open, and for a place half shut in
     */
    private record Land(String day, String night, String in, String... echo) {
    }

    private static final Land MEADOW = new Land(S + "riverworld/halo_ext/halo_ext", S + "deadlock/deadlock_air/deadlock_air",
            S + "riverworld/riverworld_interior/riverworld_interior", "mountains", "cpaul_jungle4_canyon");
    private static final Land WOODS = new Land(S + "100_citadel/halo_ext/halo_ext", S + "gaurdian/gaurdian/gaurdian",
            S + "gaurdian/gaurdian_half_inside/gaurdian_half_inside", "cpaul_jungle4", "cpaul_jungle4_canyon");
    private static final Land JUNGLE = new Land(S + "010_jungle/jungle4/jungle4", S + "010_jungle/earth_ext/earth_ext",
            S + "010_jungle/jungle4_cave2/jungle4_cave2", "cpaul_jungle4", "cpaul_jungle4_canyon");
    private static final Land DESERT = new Land(S + "070_waste/desert_wind2/desert_wind2", S + "dlc/sandbox/desert_wind2/desert_wind2",
            S + "070_waste/desert_wind_inside/desert_wind_inside", "cpaul_waste_exterior", "cpaul_waste_cave");
    private static final Land ROCKS = new Land(S + "070_waste/desert_wind2/desert_wind2_cartographer", S + "dlc/sandbox/desert_wind2/desert_wind2",
            S + "070_waste/desert_wind_inside/desert_wind_inside", "cpaul_waste_exterior", "cpaul_waste_cave");
    private static final Land STORM = new Land(S + "070_waste/desert_wind2/desert_wind2_active", S + "070_waste/desert_wind2/desert_wind2_active",
            S + "070_waste/desert_wind_inside/desert_wind_inside", "cpaul_waste_exterior", "cpaul_waste_cave");
    private static final Land SAVANNA = new Land(S + "dlc/bunkerworld/bunkerworld_ext/bunkerworld_ext", S + "deadlock/deadlock_air_light/deadlock_air_light",
            S + "zanzibar/zanzibar_froman_roomtone/zanzibar_froman_roomtone", "mountains", "cpaul_jungle4_canyon");
    private static final Land SNOW = new Land(S + "dlc/sidewinder/sidewinder_ext/sidewinder_ext", S + "snowbound/alpine_wind/alpine_wind",
            S + "dlc/sidewinder/sidewinder_int/sidewinder_int", "city", "jay_voi_tight");
    private static final Land BLIZZARD = new Land(S + "dlc/lockout/blackout_loops/blackout_loops", S + "dlc/lockout/blackout_loops/blackout_loops",
            S + "snowbound/snowbound_base/snowbound_base", "city", "jay_voi_tight");
    private static final Land PEAKS = new Land(S + "120_halo/halo_ext_wind/halo_ext_wind", S + "120_halo/halo_ext_wind/halo_ext_wind",
            S + "100_citadel/alpine_wind_canyon/alpine_wind_canyon", "mountains", "cpaul_jungle4_canyon");
    private static final Land SEA = new Land(S + "100_citadel/halo_ext_ocean_layer/halo_ext_ocean_layer", S + "100_citadel/halo_ext_ocean_layer/halo_ext_ocean_layer_nobirds",
            S + "zanzibar/zanzibar_base_roomtone/zanzibar_base_roomtone", "mountains", "cpaul_jungle4_canyon");
    private static final Land HELL = same("110_hc/hc_wide_open/hc_wide_open", "jay_auditorium", "jay_cave");
    private static final Land FLESH = same("110_hc/flood_tunnel_hc/flood_tunnel_hc", "jay_cave", "jay_cave");
    private static final Land SOULS = same("110_hc/scary_loop_h3/scary_loop_h3", "arena", "jay_cave");
    private static final Land BASALT = same("120_halo/earthquake/earthquake", "jay_auditorium", "jay_cave");
    private static final Land WARPED = same("070_waste/for_int_big_quad/for_int_big_quad", "cave_salvation_cpaul", "cave");
    private static final Land END = same("salvation/forerunner_cathedral_outside/forerunner_cathedral_outside", "arena", "cave_salvation_cpaul");
    /** Where the Flood is. */
    private static final Land FLOOD = new Land(S + "050_floodvoi/floodvoi_ext/floodvoi_ext", S + "050_floodvoi/floodvoi_ext/floodvoi_ext",
            S + "050_floodvoi/flood_tunnel/flood_tunnel/flood_tunnel", "city", "jay_stone_room");

    private static final String CAVE = S + "030_outskirts/outskirts_cave/outskirts_cave";
    private static final String DEEP = S + "120_halo/halo_cave_howl/halo_cave_howl";
    private static final String BATS = S + "dlc/sidewinder/sidewinder_caves/sidewinder_caves";
    private static final String ICE = S + "snowbound/snowbound_underground/snowbound_underground";
    private static final String GREEN = S + "010_jungle/jungle4_cave/jungle4_cave";
    private static final String DARK = S + "dlc/descent/sentinel_big_spooky/sentinel_big_spooky";
    private static final String RAIN = S + "040_voi/voi_rain_loop/voi_rain_loop";
    private static final String THUNDER = S + "040_voi/voi_rain_loop/details/voi_lightning";
    /** What there is no war for on a quiet day, and no thunder. */
    private static final List<String> WAR = List.of("battle", "shells", "expl", "flyby", "panic", "rattle", "vocals"), STORMY = List.of("thunder", "lightning");
    private static final Set<String> VANILLA = Set.of("weather.rain", "weather.rain.above", "ambient.cave", "ambient.underwater.loop", "ambient.underwater.loop.additions",
            "ambient.underwater.loop.additions.rare", "ambient.underwater.loop.additions.ultra_rare", "ambient.underwater.enter", "ambient.underwater.exit");

    private static final Map<String, Bed> BEDS = new HashMap<>();
    private static JsonObject file;
    private static boolean read;
    private static Land land = MEADOW;
    private static boolean wasUnder;
    private static float roof;
    private static int look;
    private static float night;
    private static float wet;
    private static String cave = "";

    private Air() {
    }

    /** Every bed of sound that is ever asked for. */
    static Set<String> beds() {
        Set<String> out = new java.util.TreeSet<>(List.of(CAVE, DEEP, BATS, ICE, GREEN, DARK, RAIN));
        for (Land l : List.of(MEADOW, WOODS, JUNGLE, DESERT, ROCKS, STORM, SAVANNA, SNOW, BLIZZARD, PEAKS, SEA, HELL, FLESH, SOULS, BASALT, WARPED, END, FLOOD)) {
            out.addAll(List.of(l.day(), l.night(), l.in()));
        }
        return out;
    }

    private static Land same(String bed, String... echo) {
        return new Land(S + bed, S + bed, S + bed, echo);
    }

    /** What Halo's files say about air; null when there is none. */
    static JsonObject file() {
        if (!read) {
            read = true;
            file = Echo.read();
        }
        return file;
    }

    static boolean has() {
        return file() != null;
    }

    static String[] outside() {
        return land.echo();
    }

    // ------------------------------------------------------------------ one bed of sound

    private static final class Voice extends AbstractSoundInstance implements TickableSoundInstance, Echo.Heard {
        private float share;
        private float want = 1.0f;
        private boolean stopped;

        Voice(Identifier name) {
            super(name, SoundSource.AMBIENT, SoundInstance.createUnseededRandom());
            sound = new Sound(name, ConstantFloat.of(1.0f), ConstantFloat.of(1.0f), 1, Sound.Type.FILE, true, false, 16);
            soundEvent = new WeighedSoundEvents(name, null);
            attenuation = Attenuation.NONE;
            relative = true;
            volume = 0.0f;
        }

        @Override
        public WeighedSoundEvents getOrResolve(SoundManager manager) {
            return soundEvent;
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }

        @Override
        public boolean isStopped() {
            return stopped;
        }

        @Override
        public void tick() {
            share += Math.clamp(want - share, -0.02f, 0.02f);
            volume = share;
            stopped |= want <= 0.0f && share <= 0.001f;
        }

        @Override
        public float echo() {
            return -100.0f;
        }

        @Override
        public float under() {
            return 0.0f;
        }

        @Override
        public boolean placed() {
            return false;
        }
    }

    private static final class Bed {
        private final CompletableFuture<Noises.Loop> coming;
        private final float extra;
        private Noises.Loop def;
        private List<CompletableFuture<Noise>> noises;
        private float[] waits;
        private Voice voice;
        private int hold;
        private int age;
        float want;

        Bed(String path, float extra) {
            coming = Noises.loop(path);
            this.extra = extra;
        }

        /** One tick; false once nothing of it is left. */
        boolean tick() {
            if (def == null) {
                if (!coming.isDone()) {
                    return want > 0.0f;
                }
                def = coming.join();
                if (def == null) {
                    def = new Noises.Loop(List.of(), List.of());
                }
                noises = def.tracks().stream().map(t -> Noises.noise(t.loop())).toList();
                waits = new float[def.details().size()];
                for (int i = 0; i < waits.length; i++) {
                    waits[i] = ThreadLocalRandom.current().nextFloat() * def.details().get(i).high();
                }
            }
            if (def.tracks().isEmpty()) {
                return want > 0.0f;
            }
            if (voice != null && ++age > 20 && !Minecraft.getInstance().getSoundManager().isActive(voice)) {
                // The sound engine has let go of it, as it does with everything when one changes worlds.
                voice = null;
                hold = 5;
            }
            if (voice == null) {
                age = 0;
                if (want <= 0.0f) {
                    return false;
                }
                if (hold-- > 0 || !noises.stream().allMatch(CompletableFuture::isDone)) {
                    return true;
                }
                List<Blend.Strand> strands = new ArrayList<>();
                for (int i = 0; i < noises.size(); i++) {
                    Noises.Track t = def.tracks().get(i);
                    strands.add(new Blend.Strand(noises.get(i), (float) Math.pow(10.0, (t.gain() + extra + HaloSound.LOUDER + (t.rear() ? REAR : 0.0f)) / 20.0)));
                }
                voice = new Voice(Noises.tune(new Blend(strands)));
                voice.want = want;
                if (Minecraft.getInstance().getSoundManager().play(voice) == SoundEngine.PlayResult.NOT_STARTED) {
                    voice = null;
                    hold = 20;
                    return true;
                }
            }
            voice.want = want;
            if (voice.stopped) {
                return false;
            }
            if (want > 0.15f) {
                details();
            }
            return true;
        }

        private void details() {
            ThreadLocalRandom dice = ThreadLocalRandom.current();
            for (int i = 0; i < waits.length; i++) {
                Noises.Detail d = def.details().get(i);
                if ((waits[i] -= 0.05f) > 0.0f) {
                    continue;
                }
                waits[i] = Math.max(0.5f, d.low() + (d.high() - d.low()) * dice.nextFloat());
                if (!fits(d.sound())) {
                    continue;
                }
                if (d.far() <= 0.0f) {
                    HaloSound.everywhere(d.sound(), d.gain() + extra, want);
                    continue;
                }
                double yaw = d.yaw()[0] == d.yaw()[1] ? dice.nextDouble(Math.TAU) : d.yaw()[0] + (d.yaw()[1] - d.yaw()[0]) * dice.nextDouble();
                double tilt = d.tilt()[0] == d.tilt()[1] ? dice.nextDouble(0.5) : d.tilt()[0] + (d.tilt()[1] - d.tilt()[0]) * dice.nextDouble();
                double away = d.near() + (d.far() - d.near()) * dice.nextDouble();
                Vec3 ear = Minecraft.getInstance().gameRenderer.mainCamera().position();
                HaloSound.around(d.sound(), ear.add(Math.cos(yaw) * Math.cos(tilt) * away, Math.sin(tilt) * away, Math.sin(yaw) * Math.cos(tilt) * away),
                        d.gain() + extra, want);
            }
        }

        void stop() {
            if (voice != null) {
                voice.stopped = true;
                Minecraft.getInstance().getSoundManager().stop(voice);
            }
        }
    }

    /** Whether something heard now and then goes with how things are. */
    private static boolean fits(String sound) {
        String name = sound.substring(sound.lastIndexOf('/') + 1);
        if (WAR.stream().anyMatch(name::contains)) {
            return Score.mood() == Mood.Kind.BIG;
        }
        ClientLevel level = Minecraft.getInstance().level;
        return STORMY.stream().noneMatch(name::contains) || level != null && (name.equals("voi_lightning") ? level.isThundering() : level.isRaining());
    }

    // ------------------------------------------------------------------ what it sounds like here

    private static Land land(ClientLevel level, BlockPos pos) {
        Holder<Biome> biome = level.getBiome(pos);
        String name = biome.unwrapKey().map(k -> k.identifier().getPath()).orElse("");
        if (level.dimension() == Level.NETHER || biome.is(BiomeTags.IS_NETHER)) {
            return name.contains("crimson") ? FLESH : name.contains("soul") ? SOULS : name.contains("basalt") ? BASALT : name.contains("warped") ? WARPED : HELL;
        }
        if (level.dimension() == Level.END || biome.is(BiomeTags.IS_END)) {
            return END;
        }
        boolean raining = level.getRainLevel(1.0f) > 0.4f;
        float warmth = biome.value().getBaseTemperature();
        boolean snow = biome.value().getPrecipitationAt(pos, level.getSeaLevel()) == Biome.Precipitation.SNOW || warmth < 0.15f;
        if (!snow && pos.getY() > level.getSeaLevel() + 85) {
            return PEAKS;
        }
        if (snow) {
            return raining ? BLIZZARD : SNOW;
        }
        if (biome.is(BiomeTags.IS_OCEAN) || biome.is(BiomeTags.IS_BEACH) || name.contains("shore")) {
            return SEA;
        }
        if (biome.is(BiomeTags.IS_JUNGLE) || name.contains("swamp") || name.contains("lush")) {
            return JUNGLE;
        }
        if (biome.is(BiomeTags.IS_BADLANDS)) {
            return raining ? STORM : ROCKS;
        }
        if (biome.is(BiomeTags.IS_SAVANNA)) {
            return SAVANNA;
        }
        if (name.contains("desert") || !biome.value().hasPrecipitation() && warmth > 1.0f) {
            return raining ? STORM : DESERT;
        }
        return biome.is(BiomeTags.IS_FOREST) || biome.is(BiomeTags.IS_TAIGA) || name.contains("forest") || name.contains("grove") ? WOODS
                : biome.is(BiomeTags.IS_MOUNTAIN) && pos.getY() > level.getSeaLevel() + 50 ? PEAKS : MEADOW;
    }

    private static String cave(ClientLevel level, BlockPos pos) {
        String name = level.getBiome(pos).unwrapKey().map(k -> k.identifier().getPath()).orElse("");
        if (name.contains("deep_dark")) {
            return DARK;
        }
        if (name.contains("lush")) {
            return GREEN;
        }
        if (land == SNOW || land == BLIZZARD) {
            return pos.getY() < 0 ? DEEP : ICE;
        }
        return pos.getY() < 0 ? DEEP : pos.getY() < 34 ? BATS : CAVE;
    }

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        MapAir.tick();
        BEDS.values().forEach(b -> b.want = 0.0f);
        if (mc.level != null && mc.player != null && has() && !mc.isPaused()) {
            listen(mc, mc.level);
        } else if (mc.isPaused()) {
            return;
        }
        for (Iterator<Bed> it = BEDS.values().iterator(); it.hasNext(); ) {
            if (!it.next().tick()) {
                it.remove();
            }
        }
    }

    private static void listen(Minecraft mc, ClientLevel level) {
        BlockPos pos = BlockPos.containing(mc.gameRenderer.mainCamera().position());
        if (look-- <= 0) {
            look = 20;
            Mood.Kind mood = Score.mood();
            land = mood == Mood.Kind.FLOOD || mood == Mood.Kind.EERIE ? FLOOD : land(level, pos);
            int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ());
            cave = level.dimensionType().hasSkyLight() && land != FLOOD && land != END && pos.getY() < top - 12 && pos.getY() < level.getSeaLevel() + 20 && Echo.built() < 0.4f ? cave(level, pos) : "";
        }
        boolean under = Echo.under();
        if (under != wasUnder) {
            wasUnder = under;
            HaloSound.everywhere(file().getAsJsonObject("water").get(under ? "in" : "out").getAsString(), 0.0f, 1.0f);
        }
        if (MapAir.here()) {
            // Halo's own maps have airs of their own, room by room.
            if (under) {
                JsonObject water = file().getAsJsonObject("water");
                want(water.get("bed").getAsString(), 1.0f, water.get("gain").getAsFloat());
            }
            MapAir.beds((path, share) -> want(path, share * (under ? 0.12f : 1.0f), 0.0f));
            return;
        }
        long time = level.getOverworldClockTime() % 24000L;
        night += Math.clamp((time > 13200L && time < 22800L ? 1.0f : 0.0f) - night, -0.004f, 0.004f);
        float covered = level.dimensionType().hasSkyLight() ? Math.clamp((0.5f - Echo.open()) / 0.4f, 0.0f, 1.0f) : 0.0f;
        roof += (covered - roof) * 0.08f;
        float all = under ? 0.12f : 1.0f;
        if (under) {
            JsonObject water = file().getAsJsonObject("water");
            want(water.get("bed").getAsString(), 1.0f, water.get("gain").getAsFloat());
        }
        float in = roof;
        if (!cave.isEmpty() && roof > 0.6f) {
            want(cave, all, 0.0f);
            return;
        }
        // The one sinks as the other rises, and what is left of the open comes in through whatever is not shut.
        float out = all * (1.0f - 0.88f * in);
        if (land.day().equals(land.night())) {
            want(land.day(), land.in().equals(land.day()) ? all : out, 0.0f);
        } else {
            want(land.day(), out * (float) Math.sqrt(1.0f - night), 0.0f);
            want(land.night(), out * (float) Math.sqrt(night), 0.0f);
        }
        if (!land.in().equals(land.day())) {
            want(land.in(), all * in, 0.0f);
        }
        float rain = level.precipitationAt(pos) == Biome.Precipitation.RAIN ? level.getRainLevel(1.0f) : 0.0f;
        wet += (rain - wet) * 0.05f;
        want(RAIN, all * wet * (1.0f - 0.72f * in), 6.0f);
    }

    private static void want(String path, float share, float extra) {
        if (share <= 0.02f || path.isEmpty()) {
            return;
        }
        Bed b = BEDS.computeIfAbsent(path, p -> new Bed(p, extra));
        b.want = Math.max(b.want, Math.min(1.0f, share));
    }

    /** Whether Halo has something to be heard in place of this. */
    public static boolean instead(SoundInstance sound) {
        if (sound instanceof Echo.Heard || !sound.getIdentifier().getNamespace().equals("minecraft")) {
            return false;
        }
        String name = sound.getIdentifier().getPath();
        if (name.equals("entity.lightning_bolt.thunder") && has()) {
            Vec3 ear = Minecraft.getInstance().gameRenderer.mainCamera().position();
            Vec3 to = new Vec3(sound.getX(), sound.getY(), sound.getZ()).subtract(ear);
            double off = to.length();
            // Thunder carries much farther than anything else; it only grows a little fainter.
            HaloSound.around(THUNDER, ear.add(to.scale(Math.min(off, 12.0) / Math.max(off, 0.01))), 17.0f - (float) Math.min(15.0, off * 0.05), 1.0f);
            return true;
        }
        return (VANILLA.contains(name) || name.startsWith("ambient.") && (name.endsWith(".loop") || name.endsWith(".mood") || name.endsWith(".additions"))) && has();
    }

    /** In words, for whoever wants to know. */
    public static String now() {
        StringBuilder out = new StringBuilder();
        BEDS.forEach((p, b) -> out.append(p.substring(p.lastIndexOf('/') + 1)).append(String.format(java.util.Locale.ROOT, " %.2f/%.2f ", b.voice == null ? 0.0f : b.voice.share, b.want)));
        return out + String.format(java.util.Locale.ROOT, "| roof %.2f night %.2f wet %.2f cave '%s'", roof, night, wet, cave.substring(cave.lastIndexOf('/') + 1)) + MapAir.now();
    }

    /** The sound engine starts over. */
    static void clear() {
        BEDS.values().forEach(Bed::stop);
        BEDS.clear();
        MapAir.clear();
        read = false;
        file = null;
        look = 0;
    }
}
