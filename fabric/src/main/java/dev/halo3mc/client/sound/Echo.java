package dev.halo3mc.client.sound;

import com.google.gson.JsonObject;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloFiles;
import dev.halo3mc.mixin.ChannelAccessor;
import dev.halo3mc.mixin.SoundManagerAccessor;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Iterator;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.ClipContext;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.sounds.BlockSoundSet;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.AL11;
import org.lwjgl.openal.ALC;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.EXTEfx;

/**
 * The room the player hears everything in. Halo's levels name an echo for every place in them; here a place is felt out
 * instead, by how far it is to the walls and what they are made of, and gets the echo Halo gives to one like it. Sounds
 * behind walls lose their bright side, far ones too, and with water over his ears hardly anything is left.
 */
public final class Echo {
    /** An echo as Halo's files have it: loudness in decibels, times in seconds. */
    record Room(float room, float roomHigh, float decay, float decayHigh, float first, float firstAfter, float rest, float restAfter,
                float diffusion, float density, float high) {
        static final Room NONE = new Room(-100.0f, 0.0f, 1.0f, 0.5f, -100.0f, 0.02f, -100.0f, 0.03f, 1.0f, 1.0f, 5000.0f);

        Room toward(Room to, float s) {
            return new Room(mix(room, to.room, s), mix(roomHigh, to.roomHigh, s), mix(decay, to.decay, s), mix(decayHigh, to.decayHigh, s),
                    mix(first, to.first, s), mix(firstAfter, to.firstAfter, s), mix(rest, to.rest, s), mix(restAfter, to.restAfter, s),
                    mix(diffusion, to.diffusion, s), mix(density, to.density, s), mix(high, to.high, s));
        }

        /** The same room with something in it, or on its walls, that swallows sound. */
        Room softer(float soft) {
            return new Room(room - 9.0f * soft, roomHigh - 8.0f * soft, decay * (1.0f - 0.55f * soft), decayHigh * (1.0f - 0.4f * soft), first - 3.0f * soft,
                    firstAfter, rest - 3.0f * soft, restAfter, diffusion, density, high);
        }

        boolean near(Room o) {
            return Math.abs(room - o.room) < 0.05f && Math.abs(roomHigh - o.roomHigh) < 0.1f && Math.abs(decay - o.decay) < 0.01f
                    && Math.abs(first - o.first) < 0.1f && Math.abs(rest - o.rest) < 0.1f && Math.abs(firstAfter - o.firstAfter) < 0.001f;
        }
    }

    /** The sound engine, for all that is playing. */
    public interface Voices {
        Map<SoundInstance, ChannelAccess.ChannelHandle> halo3mc$voices();
    }

    /** Something that knows how much of it goes into the room. */
    interface Heard {
        /** Decibels into the room; -64 and less for nothing. */
        float echo();

        /** Decibels left of it with water over the ears. */
        float under();

        /** Whether it is anywhere at all, for walls to be in the way. */
        boolean placed();
    }

    /** Halo's own shares are for speakers across a room; this much more is needed to notice the hall one stands in. Ours. */
    private static final float WET = 6.0f;
    private static final int WAYS = 64, EACH_TICK = 8;
    private static final double FAR = 48.0;
    private static final Vec3[] WAY = new Vec3[WAYS];
    private static final float[] REACH = new float[WAYS];
    private static final float[] SOFT = new float[WAYS];
    private static final float[] BUILT = new float[WAYS];

    static {
        for (int i = 0; i < WAYS; i++) {
            double y = 1.0 - 2.0 * (i + 0.5) / WAYS;
            double r = Math.sqrt(1.0 - y * y);
            double a = i * 2.399963229728653;
            WAY[i] = new Vec3(Math.cos(a) * r, y, Math.sin(a) * r);
            REACH[i] = (float) FAR;
        }
    }

    private static final class Ear {
        int look;
        int seen;
        /** Decibels lost on the way, all of it and its bright side. */
        float lost;
        float dull;
        float sentDirect = Float.NaN;
        float sentHigh;
        float sentRoom;
    }

    private static final Map<SoundInstance, Ear> EARS = new IdentityHashMap<>();
    private static Map<String, Room> rooms;
    private static int turn;
    private static int next;
    private static float open = 1.0f;
    private static float size = (float) FAR;
    private static float soft;
    private static float built;
    private static boolean under;
    private static String place = "";
    private static Room now = Room.NONE;
    private static Room sent;
    private static long context;
    private static boolean able;
    private static int slot;
    private static int effect;
    private static int filter;

    private Echo() {
    }

    private static float mix(float a, float b, float s) {
        return a + (b - a) * s;
    }

    private static float times(float decibels) {
        return (float) Math.pow(10.0, decibels / 20.0);
    }

    // ------------------------------------------------------------------ Halo's rooms

    private static Map<String, Room> rooms() {
        if (rooms == null) {
            rooms = new HashMap<>();
            JsonObject all = Air.file();
            if (all != null) {
                all.getAsJsonObject("echoes").entrySet().forEach(e -> {
                    JsonObject o = e.getValue().getAsJsonObject();
                    rooms.put(e.getKey(), new Room(num(o, "room"), num(o, "room_high"), num(o, "decay"), num(o, "decay_high"), num(o, "first"), num(o, "first_after"),
                            num(o, "rest"), num(o, "rest_after"), num(o, "diffusion"), num(o, "density"), num(o, "high")));
                });
            }
        }
        return rooms;
    }

    private static float num(JsonObject o, String name) {
        return o.has(name) ? o.get(name).getAsFloat() : 0.0f;
    }

    /** How much of what is above and around the player is open, 0 to 1. */
    static float open() {
        return open;
    }

    /** How much of what stands around has been put there by somebody, 0 to 1. */
    static float built() {
        return built;
    }

    static boolean under() {
        return under;
    }

    /** In words, for whoever wants to know. */
    public static String now() {
        return (able ? "" : "no echo to be had; ") + place + String.format(java.util.Locale.ROOT, ", open %.2f, %.1f blocks to the walls, soft %.2f, built %.2f", open, size, soft, built);
    }

    /** Which of Halo's rooms this one is like. */
    private static String like() {
        if (under) {
            return "underwater";
        }
        String own = MapAir.echo();
        if (!own.isEmpty()) {
            return own;
        }
        String[] out = Air.outside();
        if (open > 0.55f) {
            return out[0];
        }
        if (open > 0.16f) {
            return out[1];
        }
        if (size < 2.2f) {
            return soft > 0.5f ? "room" : built > 0.5f ? "jay_hallway" : "cpaul_tight_hallway";
        }
        if (size < 4.0f) {
            return built > 0.5f ? soft > 0.5f ? "room" : "jay_stone_room" : "cpaul_jungle4_cave";
        }
        if (size < 8.0f) {
            return built > 0.5f ? "jay_stone_room_larger" : "jay_cave";
        }
        return built > 0.5f ? size < 14.0f ? "jay_hangar" : "jay_auditorium" : size < 14.0f ? "cave" : "cave_salvation_cpaul";
    }

    // ------------------------------------------------------------------ feeling out the room

    private static float softness(BlockState s) {
        ResourceKey<BlockSoundSet> t = s.getSounds().orElse(null);
        if (t == BlockSoundSets.WOOL || t == BlockSoundSets.SNOW || t == BlockSoundSets.POWDER_SNOW || t == BlockSoundSets.MOSS || t == BlockSoundSets.MOSS_CARPET) {
            return 1.0f;
        }
        if (t == BlockSoundSets.GRASS || t == BlockSoundSets.CHERRY_LEAVES || t == BlockSoundSets.AZALEA_LEAVES || t == BlockSoundSets.SAND || t == BlockSoundSets.GRAVEL
                || t == BlockSoundSets.ROOTED_DIRT || t == BlockSoundSets.MUD || t == BlockSoundSets.SOUL_SAND || t == BlockSoundSets.HONEY_BLOCK || t == BlockSoundSets.SLIME_BLOCK) {
            return 0.7f;
        }
        return t == BlockSoundSets.WOOD || t == BlockSoundSets.BAMBOO_WOOD || t == BlockSoundSets.CHERRY_WOOD || t == BlockSoundSets.NETHER_WOOD || t == BlockSoundSets.NETHERRACK
                || t == BlockSoundSets.CROP ? 0.35f : 0.0f;
    }

    /** Whether somebody has put it there: worked stone, metal, planks, glass. */
    private static boolean worked(BlockState s) {
        ResourceKey<BlockSoundSet> t = s.getSounds().orElse(null);
        return t == BlockSoundSets.METAL || t == BlockSoundSets.COPPER || t == BlockSoundSets.GLASS || t == BlockSoundSets.WOOL || t == BlockSoundSets.WOOD || t == BlockSoundSets.NETHERITE_BLOCK
                || t == BlockSoundSets.NETHER_BRICKS || t == BlockSoundSets.DEEPSLATE_BRICKS || t == BlockSoundSets.DEEPSLATE_TILES || t == BlockSoundSets.LANTERN
                || t == BlockSoundSets.STONE && !s.is(net.minecraft.tags.BlockTags.BASE_STONE_OVERWORLD) && !s.is(net.minecraft.tags.BlockTags.STONE_ORE_REPLACEABLES);
    }

    private static void feel(ClientLevel level, Vec3 ear) {
        for (int n = 0; n < EACH_TICK; n++) {
            int i = next = (next + 29) % WAYS;
            BlockHitResult hit = level.clip(new ClipContext(ear, ear.add(WAY[i].scale(FAR)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                    CollisionContext.empty()));
            if (hit.getType() == HitResult.Type.MISS) {
                REACH[i] = (float) FAR;
                SOFT[i] = 0.0f;
                BUILT[i] = 0.0f;
            } else {
                BlockState s = level.getBlockState(hit.getBlockPos());
                REACH[i] = (float) hit.getLocation().distanceTo(ear);
                SOFT[i] = softness(s);
                BUILT[i] = worked(s) ? 1.0f : 0.0f;
            }
        }
        float free = 0.0f;
        float all = 0.0f;
        float way = 0.0f;
        float hits = 0.0f;
        float swallowed = 0.0f;
        float by = 0.0f;
        for (int i = 0; i < WAYS; i++) {
            boolean gone = REACH[i] >= FAR - 0.01;
            if (WAY[i].y > -0.12) {
                all++;
                free += gone ? 1.0f : 0.0f;
            }
            way += REACH[i];
            if (!gone) {
                hits++;
                swallowed += SOFT[i];
                by += BUILT[i];
            }
        }
        open += (free / all - open) * 0.25f;
        size += (way / WAYS - size) * 0.25f;
        soft += ((hits > 0.0f ? swallowed / hits : 0.0f) - soft) * 0.25f;
        built += ((hits > 0.0f ? by / hits : 0.0f) - built) * 0.25f;
    }

    // ------------------------------------------------------------------ keeping it up

    /** Whether the sound engine that is there now can do it; it may be another than a moment ago. */
    private static boolean ready() {
        long here = ALC10.alcGetCurrentContext();
        if (here == 0L) {
            return false;
        }
        if (here != context) {
            context = here;
            sent = null;
            EARS.clear();
            able = false;
            try {
                long device = ALC10.alcGetContextsDevice(here);
                if (ALC.getCapabilities() != null && ALC10.alcIsExtensionPresent(device, "ALC_EXT_EFX")) {
                    AL10.alGetError();
                    slot = EXTEfx.alGenAuxiliaryEffectSlots();
                    effect = EXTEfx.alGenEffects();
                    filter = EXTEfx.alGenFilters();
                    EXTEfx.alEffecti(effect, EXTEfx.AL_EFFECT_TYPE, EXTEfx.AL_EFFECT_EAXREVERB);
                    EXTEfx.alFilteri(filter, EXTEfx.AL_FILTER_TYPE, EXTEfx.AL_FILTER_LOWPASS);
                    able = AL10.alGetError() == AL10.AL_NO_ERROR;
                }
            } catch (RuntimeException | LinkageError e) {
                Halo3Mod.LOGGER.warn("Halo 3: rooms do not echo here: {}", e.toString());
            }
        }
        return able;
    }

    private static void set(Room r) {
        EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_GAIN, Math.clamp(times(r.room), 0.0f, 1.0f));
        EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_GAINHF, Math.clamp(times(r.roomHigh), 0.0f, 1.0f));
        EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_DECAY_TIME, Math.clamp(r.decay, 0.1f, 20.0f));
        EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_DECAY_HFRATIO, Math.clamp(r.decayHigh, 0.1f, 2.0f));
        EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_REFLECTIONS_GAIN, Math.clamp(times(r.first), 0.0f, 3.16f));
        EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_REFLECTIONS_DELAY, Math.clamp(r.firstAfter, 0.0f, 0.3f));
        EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_LATE_REVERB_GAIN, Math.clamp(times(r.rest), 0.0f, 10.0f));
        EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_LATE_REVERB_DELAY, Math.clamp(r.restAfter, 0.0f, 0.1f));
        EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_DIFFUSION, Math.clamp(r.diffusion, 0.0f, 1.0f));
        EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_DENSITY, Math.clamp(r.density, 0.0f, 1.0f));
        EXTEfx.alEffectf(effect, EXTEfx.AL_EAXREVERB_HFREFERENCE, Math.clamp(r.high, 1000.0f, 20000.0f));
        EXTEfx.alAuxiliaryEffectSloti(slot, EXTEfx.AL_EFFECTSLOT_EFFECT, effect);
    }

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (!ready()) {
            return;
        }
        Room want = Room.NONE;
        if (mc.level != null && mc.player != null && Air.has()) {
            var camera = mc.gameRenderer.mainCamera();
            under = camera.getFogType() == FogType.WATER;
            if (!mc.isPaused()) {
                feel(mc.level, camera.position());
            }
            place = like();
            want = rooms().getOrDefault(place, Room.NONE);
            if (!under && open <= 0.55f && MapAir.echo().isEmpty()) {
                want = want.softer(soft);
            }
        } else {
            place = "nowhere";
            under = false;
        }
        now = now.toward(want, 0.12f);
        if (sent == null || !sent.near(now)) {
            sent = now;
            set(now);
        }
        turn++;
        Map<SoundInstance, ChannelAccess.ChannelHandle> voices = ((Voices) ((SoundManagerAccessor) mc.getSoundManager()).halo3mc$engine()).halo3mc$voices();
        voices.forEach((s, v) -> {
            Ear ear = EARS.get(s);
            if (ear != null) {
                ear.seen = turn;
                shape(s, v, ear);
            }
        });
        for (Iterator<Ear> it = EARS.values().iterator(); it.hasNext(); ) {
            if (it.next().seen < turn - 2) {
                it.remove();
            }
        }
    }

    /** A sound has just been handed to the sound engine. */
    public static void begun(SoundInstance s, ChannelAccess.ChannelHandle v) {
        if (!able || !Air.has()) {
            return;
        }
        Ear ear = new Ear();
        ear.seen = turn;
        EARS.put(s, ear);
        shape(s, v, ear);
    }

    // ------------------------------------------------------------------ one sound

    private static void shape(SoundInstance s, ChannelAccess.ChannelHandle v, Ear ear) {
        SoundSource kind = s.getSource();
        boolean flat = kind == SoundSource.MUSIC || kind == SoundSource.UI;
        float echo;
        float left;
        boolean placed;
        if (s instanceof Heard h) {
            echo = h.echo();
            left = h.under();
            placed = h.placed();
        } else {
            placed = !s.isRelative() && s.getAttenuation() != SoundInstance.Attenuation.NONE;
            echo = flat || !placed ? -64.0f : -9.0f;
            left = flat || kind == SoundSource.AMBIENT ? 0.0f : -14.0f;
        }
        Vec3 at = Minecraft.getInstance().gameRenderer.mainCamera().position();
        double off = placed ? at.distanceTo(new Vec3(s.getX(), s.getY(), s.getZ())) : 0.0;
        if (placed && ear.look-- <= 0) {
            ear.look = 4 + (System.identityHashCode(s) & 3);
            way(at, new Vec3(s.getX(), s.getY(), s.getZ()), off, ear);
        }
        float direct = ear.lost;
        // The air itself swallows what is bright, a little with every block.
        float high = ear.dull - (float) Math.min(24.0, off * 0.06);
        // What comes from afar is more echo than sound.
        float room = echo <= -60.0f ? -100.0f : Math.min(0.0f, echo + WET + (float) Math.min(9.0, off * 0.07)) + ear.lost * 0.5f;
        if (under) {
            direct += off < 2.5 ? left * 0.35f : left;
            high -= left < 0.0f ? 14.0f : 0.0f;
        }
        if (Math.abs(direct - ear.sentDirect) < 0.4f && Math.abs(high - ear.sentHigh) < 0.8f && Math.abs(room - ear.sentRoom) < 0.5f) {
            return;
        }
        ear.sentDirect = direct;
        ear.sentHigh = high;
        ear.sentRoom = room;
        float d = Math.clamp(times(direct), 0.0f, 1.0f);
        float dh = Math.clamp(times(high), 0.0f, 1.0f);
        float r = room <= -60.0f ? 0.0f : Math.clamp(times(room), 0.0f, 1.0f);
        float rh = Math.clamp(times(high * 0.5f), 0.0f, 1.0f);
        v.execute(channel -> {
            int source = ((ChannelAccessor) channel).halo3mc$source();
            EXTEfx.alFilterf(filter, EXTEfx.AL_LOWPASS_GAIN, d);
            EXTEfx.alFilterf(filter, EXTEfx.AL_LOWPASS_GAINHF, dh);
            AL10.alSourcei(source, EXTEfx.AL_DIRECT_FILTER, filter);
            if (r > 0.0f) {
                EXTEfx.alFilterf(filter, EXTEfx.AL_LOWPASS_GAIN, r);
                EXTEfx.alFilterf(filter, EXTEfx.AL_LOWPASS_GAINHF, rh);
                AL10.alSourcei(source, EXTEfx.AL_AUXILIARY_SEND_FILTER_GAIN_AUTO, AL10.AL_FALSE);
                AL11.alSource3i(source, EXTEfx.AL_AUXILIARY_SEND_FILTER, slot, 0, filter);
            } else {
                AL11.alSource3i(source, EXTEfx.AL_AUXILIARY_SEND_FILTER, EXTEfx.AL_EFFECTSLOT_NULL, 0, EXTEfx.AL_FILTER_NULL);
            }
            AL10.alGetError();
        });
    }

    /** What stands between a sound and the ear. */
    private static void way(Vec3 ear, Vec3 at, double off, Ear out) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || off < 1.5) {
            out.lost = 0.0f;
            out.dull = 0.0f;
            return;
        }
        Vec3 toward = at.subtract(ear).scale(1.0 / off);
        Vec3 end = at.subtract(toward.scale(Math.min(1.1, off * 0.4)));
        float lost = 0.0f;
        float dull = 0.0f;
        if (blocked(level, ear, end)) {
            Vec3 half = ear.add(end).scale(0.5);
            Vec3 side = new Vec3(-toward.z, 0.0, toward.x).scale(Math.min(3.0, 0.5 + off * 0.12));
            Vec3 above = half.add(0.0, Math.min(4.0, 1.0 + off * 0.15), 0.0);
            if (free(level, ear, above, end) || free(level, ear, half.add(side), end) || free(level, ear, half.subtract(side), end)) {
                // It bends around whatever that is.
                lost = -3.0f;
                dull = -8.0f;
            } else {
                float thick = thickness(level, ear, end, Math.min(off, 48.0));
                lost = -5.0f - Math.min(19.0f, thick * 2.2f);
                dull = -10.0f - Math.min(20.0f, thick * 3.0f);
            }
        }
        boolean first = Float.isNaN(out.sentDirect);
        out.lost = first ? lost : mix(out.lost, lost, 0.6f);
        out.dull = first ? dull : mix(out.dull, dull, 0.6f);
    }

    private static boolean free(ClientLevel level, Vec3 from, Vec3 by, Vec3 to) {
        return !blocked(level, from, by) && !blocked(level, by, to);
    }

    private static boolean blocked(ClientLevel level, Vec3 from, Vec3 to) {
        return level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty())).getType()
                != HitResult.Type.MISS;
    }

    /** Blocks of solid stuff on the line between two points. */
    private static float thickness(ClientLevel level, Vec3 from, Vec3 to, double most) {
        double off = from.distanceTo(to);
        int steps = (int) Math.ceil(Math.min(off, most));
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        float thick = 0.0f;
        for (int i = 0; i < steps; i++) {
            Vec3 p = from.lerp(to, (i + 0.5) / steps);
            pos.set(p.x, p.y, p.z);
            BlockState s = level.getBlockState(pos);
            thick += s.isAir() || s.getCollisionShape(level, pos).isEmpty() ? 0.0f : 1.0f + softness(s) * 0.5f;
        }
        return thick;
    }

    /** His files have changed. */
    static void clear() {
        rooms = null;
    }

    static JsonObject read() {
        try {
            byte[] file = HaloFiles.read("air.json");
            return file == null ? null : com.google.gson.JsonParser.parseString(new String(file, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException | RuntimeException e) {
            Halo3Mod.LOGGER.warn("Halo 3: its air cannot be read: {}", e.toString());
            return null;
        }
    }
}
