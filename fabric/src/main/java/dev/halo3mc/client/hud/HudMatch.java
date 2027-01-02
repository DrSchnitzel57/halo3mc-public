package dev.halo3mc.client.hud;

import dev.halo3mc.client.arms.Aim;
import dev.halo3mc.client.match.MatchClient;
import dev.halo3mc.client.model.HaloTextures;
import dev.halo3mc.combat.HaloDual;
import dev.halo3mc.combat.HaloGroundWeaponEntity;
import dev.halo3mc.combat.HaloWeaponItem;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.mark.Marks;
import dev.halo3mc.match.MatchFile;
import dev.halo3mc.match.MatchView;
import dev.halo3mc.match.MatchView.Chair;
import dev.halo3mc.match.MatchView.Sign;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix3x2f;
import org.joml.Vector2f;

/** The visor in a match: Halo's own score bars, medals, who is who, how long until one is back, and who has won. */
public final class HudMatch {
    private static final String MEDALS = "ui/chud/bitmaps/medals/medals";
    private static final String POP = "ui/chud/animations/medal_animation";
    /** From one score bar to the next, as the file has it. */
    private static final float BARS = 26.0f;
    /** How long a medal stays, in seconds. */
    private static final float STAYS = 4.0f;
    private static final float ROW = 27.0f;

    private record Medal(int sprite, float since) {
    }

    private static List<Medal> WON = new ArrayList<>();
    private static final HudCanvas.Paint PAINT = new HudCanvas.Paint();
    private static final Matrix3x2f TO = new Matrix3x2f();
    private static boolean results;
    private static float opened;

    private HudMatch() {
    }

    public static boolean on() {
        MatchView v = MatchClient.view();
        return v != null && v.stage() == 1;
    }

    public static void clear() {
        WON.clear();
        results = false;
    }

    /** Whether the match is over and everybody looks at how it went. */
    public static void results(boolean show) {
        if (show && !results) {
            opened = HaloVisor.now();
        }
        results = show;
    }

    public static void medal(String name) {
        HudFile file = HudFile.get();
        int at = file == null ? -1 : file.skins.get("default").medals.indexOf(name);
        HudFile.Sheet sheet = at < 0 ? null : file.sheets.get(MEDALS);
        if (sheet != null && at < sheet.sprites().length) {
            WON.add(new Medal(at, HaloVisor.now()));
        }
    }

    // ------------------------------------------------------------------ Halo's own board

    /** Tells the board how it stands. @return false outside a match */
    static boolean fill(HudState s, HudFile.Skin skin) {
        MatchView v = MatchClient.view();
        Chair me = v == null ? null : v.mine();
        if (me == null) {
            return false;
        }
        s.set("game_state/" + switch (v.kind()) {
            case "ctf" -> "mp_ctf";
            case "oddball" -> "mp_oddball";
            case "koth" -> "mp_king";
            case "infection" -> "mp_infection";
            case "assault" -> "mp_assault";
            case "territories" -> "mp_territories";
            case "juggernaut" -> "mp_juggernaut";
            case "vip" -> "mp_vip";
            default -> "mp_slayer";
        }).set("game_state/" + (v.teams() > 0 ? "multi_team" : "multi_ffa"));
        s.set("game_engine_state/variant_name_available");
        HudText.SAID.put("chud_variant_name", v.note().isEmpty() ? v.title() : v.note());
        int left = left(v);
        if (left >= 0) {
            s.set("game_engine_state/time_left_available");
            HudText.SAID.put("chud_time_left", clock(left));
        }
        int[] score = scores(v, me);
        int goal = v.goal() * Math.max(1, v.kind().equals("infection") ? 1 : v.rounds());
        s.set("game_engine_state/friendly_score_available").set("game_engine_state/enemy_score_available", v.chairs().size() > 1 && !v.kind().equals("firefight") && !v.kind().equals("royale"));
        s.value("s_b_friendly_score", score[0]).value("s_b_enemy_score", score[1]);
        s.value("s_b_max_score", Math.max(1, goal > 0 ? goal : Math.max(score[0], score[1])));
        skin.give("scoreboard_friendly", colour(v.teams() > 0 ? me.team() : me.colour()));
        skin.give("scoreboard_enemy", colour(score[2]));
        Sign held = v.signs().stream().filter(x -> x.seat() >= 0 && !x.kind().equals("leader")).findFirst().orElse(null);
        boolean friend = v.carries() || held != null && v.friend(v.chairs().get(held.seat()), me);
        s.set("game_engine_state/friendly_posession", friend).set("game_engine_state/enemy_posession", held != null && !friend);
        if (v.kind().equals("koth")) {
            Sign hill = v.signs().stream().filter(x -> x.kind().equals("defend") || x.kind().equals("attack")).findFirst().orElse(null);
            s.set("game_engine_state/friendly_posession", hill != null && hill.kind().equals("defend"));
            s.set("game_engine_state/enemy_posession", hill != null && hill.kind().equals("attack"));
        }
        if (v.kind().equals("ctf")) {
            // Halo's own three lines about flags.
            boolean ours = v.carries() || v.signs().stream().anyMatch(x -> x.kind().equals("defend") && x.seat() >= 0 && x.team() != me.team());
            boolean home = v.signs().stream().anyMatch(x -> x.seat() < 0 && x.team() == me.team() && !x.kind().equals("goal"));
            boolean down = v.signs().stream().anyMatch(x -> x.seat() < 0 && x.team() == me.team() && x.share() >= 0.0f);
            s.set("game_engine_state/variant_custom_a", ours).set("game_engine_state/variant_custom_b", !home).set("game_engine_state/variant_custom_c", down);
        }
        return true;
    }

    /** His own, the best of the others, and whose colours that one has. */
    private static int[] scores(MatchView v, Chair me) {
        int[] out = {v.kind().equals("royale") ? me.kills() : me.score(), 0, 8};
        if (v.teams() > 0) {
            out[0] = v.points()[me.team()];
            int best = -1;
            for (int i = 0; i < v.teams(); i++) {
                best = i != me.team() && (best < 0 || v.points()[i] > v.points()[best]) ? i : best;
            }
            out[1] = best < 0 ? 0 : v.points()[best];
            out[2] = best;
            return out;
        }
        if (v.kind().equals("royale")) {
            return out;
        }
        Chair best = v.chairs().stream().filter(c -> c != me && c.here()).max(Comparator.comparingInt(Chair::score)).orElse(null);
        if (best != null) {
            out[1] = best.score();
            out[2] = best.colour();
        }
        return out;
    }

    /** Where the bars go: whoever is ahead is on top. */
    static boolean anchor(String name, float right, float bottom, Vector2f out) {
        MatchView v = MatchClient.view();
        Chair me = v == null ? null : v.mine();
        if (me == null || !name.startsWith("s_b_")) {
            return false;
        }
        int[] s = scores(v, me);
        boolean mine = name.startsWith("s_b_friendly");
        boolean top = mine == s[0] >= s[1];
        out.set(right, bottom - (top ? BARS : 0.0f));
        return true;
    }

    private static int left(MatchView v) {
        return v.left() < 0 ? -1 : Math.max(0, Math.round(v.left() / 20.0f - MatchClient.since()));
    }

    private static String clock(int seconds) {
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    /** One of the colours teams have, as a screen shows it. */
    public static int colour(int team) {
        MatchFile file = MatchFile.get();
        if (file == null || team < 0 || team >= file.teams.length) {
            return 0x8CA0B4;
        }
        int out = 0;
        for (float c : file.teams[team]) {
            out = out << 8 | Math.clamp(Math.round((float) Math.pow(c, 1.0 / 2.2) * 255.0f), 0, 255);
        }
        return out;
    }

    // ------------------------------------------------------------------ over it

    static void draw(HudCanvas canvas, HudFile.Skin skin, float now) {
        MatchView v = MatchClient.view();
        if (v == null) {
            return;
        }
        medals(canvas, skin, now);
        if (!v.where().isEmpty()) {
            words(canvas, HudFont.of("full_screen_hud_message"), v.where(), 150.0f, 520.0f, 0.85f, 0.0f, 0xFF000000 | skin.colour("highlight"), 0.9f);
        }
        for (Sign s : v.signs()) {
            if (s.kind().equals("edge") && s.share() >= 0.0f) {
                float beat = 0.75f + 0.25f * (float) Math.sin(now * 9.0f);
                words(canvas, HudFont.of("title"), "Return to the battlefield", canvas.wide * 0.5f, 190.0f, 0.9f, 0.0f, 0xFFFF5A3C, beat);
                words(canvas, HudFont.of("full_screen_hud_message"), String.valueOf(Math.max(1, Math.round(s.number() - MatchClient.since()))), canvas.wide * 0.5f, 232.0f, 1.6f, 0.0f, 0xFFFFFFFF, 1.0f);
            }
        }
        boolean asks = Minecraft.getInstance().options.keyPlayerList.isDown();
        if (v.kind().equals("royale")) {
            HudRoyale.draw(canvas, skin, v, asks);
            burning(canvas, v, now);
        } else if (asks) {
            table(canvas, v, 1.0f);
        }
    }

    /** Whoever is outside of the ring is told. */
    private static void burning(HudCanvas canvas, MatchView v, float now) {
        Vec3 ring = HudRoyale.ring(v);
        LocalPlayer me = Minecraft.getInstance().player;
        if (me != null && me.getVehicle() instanceof dev.halo3mc.match.Pod) {
            var keys = Minecraft.getInstance().options;
            words(canvas, HudFont.of("full_screen_hud_message"), "Steer with " + keys.keyUp.getTranslatedKeyMessage().getString() + " " + keys.keyLeft.getTranslatedKeyMessage().getString() + " "
                    + keys.keyDown.getTranslatedKeyMessage().getString() + " " + keys.keyRight.getTranslatedKeyMessage().getString() + ".  " + keys.keyJump.getTranslatedKeyMessage().getString() + " falls faster.  "
                    + keys.keyPlayerList.getTranslatedKeyMessage().getString() + " shows the map.", canvas.wide * 0.5f, 560.0f, 1.0f, 0.0f, 0xFFFFFFFF, 0.9f);
        }
        for (Sign s : v.signs()) {
            if (s.kind().equals("fallen") && me != null && me.getVehicle() == null && me.position().distanceTo(s.at()) < 3.6) {
                words(canvas, HudFont.of("full_screen_hud_message"), "Calling his pod  " + Math.round(Math.max(0.0f, s.share()) * 100.0f) + "%", canvas.wide * 0.5f, 430.0f, 1.2f, 0.0f, 0xFF7FD2FF, 1.0f);
            }
        }
        if (ring != null && me != null && me.getVehicle() == null && Math.hypot(me.getX() - ring.x, me.getZ() - ring.z) > ring.y) {
            words(canvas, HudFont.of("title"), "Get back inside the ring", canvas.wide * 0.5f, 190.0f, 0.9f, 0.0f, 0xFFFF7A2E, 0.75f + 0.25f * (float) Math.sin(now * 9.0f));
            words(canvas, HudFont.of("full_screen_hud_message"), Math.round(Math.hypot(me.getX() - ring.x, me.getZ() - ring.z) - ring.y) + " m", canvas.wide * 0.5f, 232.0f, 1.3f, 0.0f, 0xFFFFFFFF, 1.0f);
        }
    }

    private static void medals(HudCanvas canvas, HudFile.Skin skin, float now) {
        WON.removeIf(m -> now - m.since > STAYS || now < m.since);
        HudFile file = HudFile.get();
        HudFile.Sheet sheet = file.sheets.get(MEDALS);
        HudFile.Motion pop = file.motions.get(POP);
        HaloTextures.Entry picture = HaloTextures.get(MEDALS);
        if (sheet == null || !picture.ready()) {
            return;
        }
        float[] at = new float[4];
        // Between the motion tracker and the words, the newest first.
        float x = canvas.wide * skin.safeX + skin.medalWidth * 0.5f;
        float y = HudFile.HIGH * skin.messages + skin.messageHeight + skin.medalWidth * 0.5f - 6.0f;
        for (int i = WON.size() - 1; i >= 0; i--) {
            Medal m = WON.get(i);
            float age = now - m.since;
            float scale = 1.0f, alpha = 1.0f, turn = 0.0f;
            if (pop != null) {
                float ms = age * 1000.0f;
                if (pop.scale != null) {
                    pop.scale.read(ms, at);
                    scale = at[0];
                }
                if (pop.alpha != null) {
                    pop.alpha.read(ms, at);
                    alpha = at[0];
                }
                if (pop.turn != null) {
                    pop.turn.read(ms, at);
                    turn = at[0];
                }
            }
            alpha *= Math.clamp((STAYS - age) / 0.5f, 0.0f, 1.0f);
            float[] s = sheet.sprite(m.sprite, 0);
            float half = skin.medalWidth * 0.5f * scale;
            TO.translation(x, y).rotate(-turn);
            canvas.quad(picture, false, TO, 0.0f, -half, -half, half, half, s[0], s[1], s[0] + s[2], s[1] + s[3], PAINT.set(HudCanvas.Kind.PICTURE, alpha, 0xFFFFFFFF));
            x += skin.medalWidth;
        }
    }

    /** What is seen while one has no body: who got him, how long it takes, and at the end how it all went. @return whether anything is */
    static boolean instead(HudCanvas canvas, HudFile.Skin skin, Minecraft mc, float now) {
        MatchView v = MatchClient.view();
        if (v == null || skin == null || v.stage() == 1 && !MatchClient.out()) {
            return false;
        }
        boolean shown = dev.halo3mc.client.match.Curtain.after();
        opened = shown ? now : opened; // first one sees who has won
        var main = mc.gameRenderer.mainRenderTarget();
        canvas.begin(skin, main.width, main.height);
        HudWords.draw(canvas, skin, now, seconds());
        medals(canvas, skin, now);
        HudFont big = HudFont.of("title"), small = HudFont.of("full_screen_hud_message");
        float middle = canvas.wide * 0.5f;
        int white = 0xFF000000 | skin.colour("highlight");
        if (v.stage() == 0) {
            float in = Math.clamp((now - opened) * 2.0f, 0.0f, 1.0f);
            boolean seen = dev.halo3mc.client.match.Curtain.on(); // below and aside, where nobody's face is
            float x = seen ? 70.0f : middle, pin = seen ? -1.0f : 0.0f;
            words(canvas, big, v.title(), x, seen ? 566.0f : 150.0f, 1.0f, pin, 0xFFFFFFFF, 1.0f);
            String map = dev.halo3mc.arena.Arenas.title(v.map());
            words(canvas, small, map + (v.goal() > 0 ? "   First to " + v.goal() : ""), x, seen ? 606.0f : 200.0f, 1.2f, pin, white, 1.0f);
            int left = left(v);
            words(canvas, small, left > 0 ? "Begins in " + left : "Getting ready", x, seen ? 640.0f : 560.0f, 1.3f, pin, white, 1.0f);
        } else if (v.stage() == 1) {
            Chair by = v.killer() >= 0 && v.killer() < v.chairs().size() ? v.chairs().get(v.killer()) : null;
            if (by != null && by != v.mine()) {
                words(canvas, small, "Killed by " + by.name(), middle, 118.0f, 1.2f, 0.0f, 0xFF000000 | colour(by.colour()), 1.0f);
            }
            int left = v.back() < 0 ? -1 : Math.max(0, (int) Math.ceil(v.back() / 20.0f - MatchClient.since()));
            words(canvas, small, left < 0 ? v.kind().equals("royale") ? "You are out. The match goes on without you" : "You are out until the next round" : left == 0 ? "Get ready" : "Back in " + left, middle, 566.0f, 1.35f, 0.0f, white, 1.0f);
            if (v.kind().equals("royale")) {
                HudRoyale.draw(canvas, skin, v, mc.options.keyPlayerList.isDown());
            } else if (mc.options.keyPlayerList.isDown()) {
                table(canvas, v, 1.0f);
            }
        } else {
            float in = Math.clamp((now - opened - 0.6f) * 3.0f, 0.0f, 1.0f);
            if (shown) {
                words(canvas, big, verdict(v), middle, 72.0f, 1.3f, 0.0f, 0xFFFFFFFF, 1.0f);
            } else if (v.stage() == 3 && results) {
                table(canvas, v, in);
                words(canvas, big, verdict(v), middle, 62.0f, 1.1f, 0.0f, 0xFFFFFFFF, Math.clamp((now - opened) * 4.0f, 0.0f, 1.0f));
            } else {
                words(canvas, big, "Round " + (v.round() + 1) + " over", middle, 62.0f, 1.0f, 0.0f, 0xFFFFFFFF, 1.0f);
                table(canvas, v, 1.0f);
            }
        }
        int black = Math.round(Math.max(dev.halo3mc.client.menu.Loading.black(), dev.halo3mc.client.match.Curtain.black()) * 255.0f);
        canvas.end(black << 24);
        return true;
    }

    private static float seconds() {
        return dev.halo3mc.client.Pictures.seconds();
    }

    private static String verdict(MatchView v) {
        Chair me = v.mine();
        if (v.kind().equals("firefight")) {
            return "Game over";
        }
        if (v.teams() > 0) {
            int best = 0;
            boolean even = false;
            for (int i = 1; i < v.teams(); i++) {
                even = v.points()[i] == v.points()[best] || v.points()[i] < v.points()[best] && even;
                best = v.points()[i] > v.points()[best] ? i : best;
            }
            return even ? "Tie" : me != null && me.team() == best ? "Victory" : "Defeat";
        }
        List<Chair> all = order(v);
        if (v.kind().equals("royale") && me != null && !all.isEmpty()) {
            int place = all.getFirst().score() - me.score() + 1;
            return place == 1 ? "Victory" : MatchClient.place(place) + " place";
        }
        if (all.size() > 1 && all.get(0).score() == all.get(1).score()) {
            return "Tie";
        }
        return all.isEmpty() ? "Game over" : all.getFirst() == me ? "Victory" : all.getFirst().name() + " wins";
    }

    private static List<Chair> order(MatchView v) {
        List<Chair> all = new ArrayList<>(v.chairs());
        all.sort(Comparator.comparingInt((Chair c) -> v.teams() > 0 ? -v.points()[c.team()] * 100 + c.team() : 0)
                .thenComparingInt(c -> -c.score()).thenComparingInt(c -> -c.kills()).thenComparingInt(Chair::deaths));
        return all;
    }

    /** Everybody and what he has done. */
    private static void table(HudCanvas canvas, MatchView v, float alpha) {
        HudFont font = HudFont.of("body_text");
        if (alpha <= 0.0f || font == null) {
            return;
        }
        List<Chair> all = order(v);
        boolean royale = v.kind().equals("royale");
        int first = all.isEmpty() ? 0 : all.getFirst().score();
        if (royale && all.size() > 16) {
            // The best of them, and wherever he is himself.
            int mine = all.indexOf(v.mine()), from = Math.clamp(mine - 5, 8, all.size() - 8);
            List<Chair> some = new ArrayList<>(all.subList(0, mine < 13 ? 16 : 8));
            if (mine >= 13) {
                some.addAll(all.subList(from, from + 8));
            }
            all = some;
        }
        float wide = 780.0f, x = (canvas.wide - wide) * 0.5f, y = 132.0f;
        float high = 34.0f + all.size() * ROW + v.teams() * 32.0f;
        box(canvas, x - 10.0f, y - 6.0f, wide + 20.0f, high + 12.0f, 0x05080C, 0.72f * alpha);
        String map = dev.halo3mc.arena.Arenas.title(v.map());
        int ice = 0xFF8FB4D6;
        words(canvas, font, v.title() + " on " + map + (v.rounds() > 1 ? "   Round " + (v.round() + 1) + " of " + v.rounds() : "")
                + (v.note().isEmpty() ? "" : "   " + v.note()), x + 6.0f, y, 1.0f, -1.0f, ice, alpha);
        float[] columns = {470.0f, 548.0f, 618.0f, 690.0f, 766.0f};
        String[] names = {"Kills", "Assists", "Deaths", "Spree", royale ? "Place" : "Score"};
        for (int i = 0; i < names.length; i++) {
            words(canvas, font, names[i], x + columns[i], y, 1.0f, 1.0f, ice, alpha);
        }
        y += 30.0f;
        int team = -1;
        for (Chair c : all) {
            if (v.teams() > 0 && c.team() != team) {
                team = c.team();
                box(canvas, x, y, wide, 28.0f, colour(team), 0.85f * alpha);
                words(canvas, font, dev.halo3mc.client.match.MatchClient.name(team), x + 10.0f, y + 2.0f, 1.1f, -1.0f, 0xFFFFFFFF, alpha);
                words(canvas, font, Integer.toString(v.points()[team]), x + columns[4], y + 2.0f, 1.1f, 1.0f, 0xFFFFFFFF, alpha);
                y += 32.0f;
            }
            boolean me = c == v.mine();
            box(canvas, x, y, wide, ROW - 2.0f, colour(c.colour()), (me ? 0.62f : 0.34f) * alpha);
            box(canvas, x, y, 6.0f, ROW - 2.0f, colour(c.colour()), alpha);
            int rgb = !c.here() ? 0xFF7C868F : me ? 0xFFFFFFFF : 0xFFD5DEE6;
            words(canvas, font, c.name(), x + 16.0f, y + 1.0f, 1.0f, -1.0f, rgb, alpha * (c.alive() || v.stage() != 1 ? 1.0f : 0.55f));
            int[] numbers = {c.kills(), c.assists(), c.deaths(), c.best(), royale ? first - c.score() + 1 : c.score()};
            for (int i = 0; i < numbers.length; i++) {
                words(canvas, font, Integer.toString(numbers[i]), x + columns[i], y + 1.0f, 1.0f, 1.0f, rgb, alpha);
            }
            y += ROW;
        }
    }

    private static void box(HudCanvas canvas, float x, float y, float wide, float high, int rgb, float alpha) {
        canvas.quad(null, false, TO.translation(x, y), 0.0f, 0.0f, 0.0f, wide, high, 0.0f, 0.0f, 1.0f, 1.0f, PAINT.set(HudCanvas.Kind.SOLID, alpha, 0xFF000000 | rgb));
    }

    private static void words(HudCanvas canvas, HudFont font, String text, float x, float y, float scale, float pin, int rgb, float alpha) {
        if (font != null && !text.isEmpty()) {
            canvas.text(font, text, x + 1.0f, y + 1.0f, scale, pin, -1.0f, 0xFF000000, alpha * 0.6f);
            canvas.text(font, text, x, y, scale, pin, -1.0f, rgb, alpha);
        }
    }

    // ------------------------------------------------------------------ what shows through walls

    /** Flags, hills and friends. */
    static List<Marks.Mark> marks() {
        MatchView v = MatchClient.view();
        Minecraft mc = Minecraft.getInstance();
        if (v == null || v.stage() != 1 || v.mine() == null || mc.level == null) {
            return List.of();
        }
        List<Marks.Mark> out = new ArrayList<>();
        Chair me = v.mine();
        for (int i = 0; i < v.signs().size(); i++) {
            Sign s = v.signs().get(i);
            if (s.kind().equals("place") || s.kind().equals("edge") || s.kind().equals("base far")) {
                continue;
            }
            Marks.Icon icon = switch (s.kind()) {
                case "flag" -> Marks.Icon.FLAG;
                case "ball" -> Marks.Icon.SKULL;
                case "hill", "contested" -> Marks.Icon.CROWN;
                case "bomb" -> Marks.Icon.BOMB;
                case "vip" -> Marks.Icon.STAR;
                case "locked" -> Marks.Icon.LOCK;
                case "defend" -> Marks.Icon.DEFEND;
                case "goal", "supply" -> Marks.Icon.GEM;
                case "fallen" -> Marks.Icon.CROSS;
                case "friend far" -> Marks.Icon.ARROW;
                default -> Marks.Icon.TARGET;
            };
            if (s.number() > 0 && s.number() <= 9 && !s.kind().equals("locked")) {
                icon = Marks.Icon.values()[Marks.Icon.ONE.ordinal() + s.number() - 1];
            }
            Marks.Tone tone = switch (s.kind()) {
                case "attack", "kill", "leader", "base" -> Marks.Tone.ENEMY;
                case "hill", "ball", "contested", "locked", "supply" -> Marks.Tone.NEUTRAL;
                default -> Marks.Tone.NORMAL;
            };
            int on = s.seat() >= 0 && s.seat() < v.chairs().size() ? v.chairs().get(s.seat()).entity() : -1;
            Entity e = on < 0 ? null : mc.level.getEntity(on);
            out.add(e == null ? new Marks.Mark("match" + i, -1, "", s.at().add(0.0, 1.9, 0.0), 0.0f, icon, tone, "", true)
                    : new Marks.Mark("match" + i, on, "", s.at(), 0.45f, icon, tone, "", true));
        }
        for (Chair c : v.chairs()) {
            Entity e = c == me || !c.alive() ? null : mc.level.getEntity(c.entity());
            if (e == null) {
                continue;
            }
            boolean friend = v.friend(c, me);
            if (friend && !v.kind().equals("infection") || friend && c.zombie()) {
                out.add(new Marks.Mark("friend" + c.entity(), c.entity(), "", e.position(), 0.35f, Marks.Icon.ARROW, Marks.Tone.NORMAL, c.name(), false));
            } else if (Aim.INSTANCE.on() == e && !e.isInvisible()) {
                out.add(new Marks.Mark("seen" + c.entity(), c.entity(), "", e.position(), 0.35f, null, friend ? Marks.Tone.NORMAL : Marks.Tone.ENEMY, c.name(), false));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ what lies before him

    /** What he could pick up here. */
    static String prompt(HudFile file, Minecraft mc, LocalPlayer player) {
        MatchView v = MatchClient.view();
        if (v == null || v.stage() != 1 || v.carries() || player.isSpectator()) {
            return "";
        }
        HaloGroundWeaponEntity near = mc.level.getEntitiesOfClass(HaloGroundWeaponEntity.class, player.getBoundingBox().inflate(1.2, 0.8, 1.2),
                e -> e.isAlive() && e.getItem().getItem() instanceof HaloWeaponItem).stream().min(Comparator.comparingDouble(e -> e.distanceToSqr(player))).orElse(null);
        if (near == null || !(near.getItem().getItem() instanceof HaloWeaponItem gun) || gun.gun() == null) {
            return "";
        }
        String path = gun.gun().path;
        if (HaloWeapons.BURDEN_IDS.contains(gun.weaponId())) {
            boolean own = v.kind().equals("ctf") && v.mine() != null && near.paint() == v.mine().team();
            return own ? "" : file.says(path, "pickup");
        }
        if (v.survival()) {
            // With a whole bag he takes whatever he walks over. Only when that is full does he have to choose.
            return full(player, near.getItem()) ? file.says(path, "swap") : "";
        }
        ItemStack first = player.getInventory().getItem(0), second = player.getInventory().getItem(1);
        if (first.isEmpty() || second.isEmpty() || first.is(near.getItem().getItem()) || second.is(near.getItem().getItem())) {
            boolean pair = player.getOffhandItem().isEmpty() && HaloDual.isDualWieldable(near.getItem()) && HaloDual.isDualWieldable(player.getMainHandItem());
            return pair ? file.says(path, "pickup_dual") : "";
        }
        String swap = file.says(path, "swap");
        return player.getOffhandItem().isEmpty() && HaloDual.isDualWieldable(near.getItem()) && HaloDual.isDualWieldable(player.getMainHandItem())
                ? swap + "\n" + file.says(path, "pickup_dual") : swap;
    }

    /** Whether there is no room for a gun in his bag, nor one of its kind. */
    public static boolean full(LocalPlayer player, ItemStack gun) {
        for (int i = 0; i < 36; i++) {
            ItemStack in = player.getInventory().getItem(i);
            if (in.isEmpty() || in.is(gun.getItem())) {
                return false;
            }
        }
        return true;
    }

    /** Whether he stands at a gun that he could take in place of the one in his hands, in a match with a whole bag. */
    public static boolean offers(LocalPlayer player) {
        return player.level().getEntitiesOfClass(HaloGroundWeaponEntity.class, player.getBoundingBox().inflate(1.2, 0.8, 1.2),
                e -> e.isAlive() && e.getItem().getItem() instanceof HaloWeaponItem).stream().anyMatch(e -> full(player, e.getItem()));
    }
}
