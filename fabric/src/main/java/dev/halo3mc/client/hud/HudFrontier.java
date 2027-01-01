package dev.halo3mc.client.hud;

import dev.halo3mc.frontier.FrontierNet;
import org.joml.Matrix3x2f;

/** What the visor says about the places out in the world: their names, and how far one has been taken. */
public final class HudFrontier {
    private static final float COMES = 0.5f, STAYS = 4.5f, GOES = 0.8f;
    private static final float WIDE = 230.0f, HIGH = 7.0f;
    private static final Matrix3x2f TO = new Matrix3x2f();
    private static final HudCanvas.Paint PAINT = new HudCanvas.Paint();

    private static String title = "", line = "";
    /** What the story wants now, and when that was said. */
    private static String goal = "";
    private static float aimed = -100.0f;
    private static final float SHOWS = 9.0f;
    private static final int STORYS = 0xFFC45A;
    private static float titled = -100.0f;
    private static FrontierNet.Taking taking;
    private static float told = -100.0f;
    private static float share;
    private static FrontierNet.Foe foe;
    private static float seen = -100.0f;
    private static float life, guard, lag;
    private static String speaker = "", speech = "";
    /** When that has been read. */
    private static float spoken = -100.0f, begun;
    /** Which line of the story this one has seen last. */
    private static int read;

    private HudFrontier() {
    }

    public static void clear() {
        titled = told = spoken = aimed = -100.0f;
        taking = null;
        goal = "";
    }

    /** Says something large, with something small under it. */
    public static void title(String what, String under) {
        title = what.toUpperCase(java.util.Locale.ROOT);
        line = under;
        titled = HaloVisor.now();
        told = -100.0f;
    }

    /** What is to be done now. */
    public static void goal(String what) {
        goal = what;
        aimed = HaloVisor.now();
    }

    /** It is there for a while, and as long as he holds the key for the list of players. */
    private static void goal(HudCanvas canvas, float now) {
        float age = now - aimed;
        boolean asks = net.minecraft.client.Minecraft.getInstance().options.keyPlayerList.isDown();
        if (goal.isEmpty() || !asks && (age < 0.0f || age > SHOWS) || speaks()) {
            if (speaks() && age < 2.0f) {
                aimed = now; // it waits until that has been read
            }
            return;
        }
        float alpha = asks ? 1.0f : Math.min(1.0f, Math.min(age / 0.3f, (SHOWS - age) / 0.8f)), middle = canvas.wide * 0.5f, y = HudFile.HIGH * 0.145f;
        canvas.text(HudFont.of("full_screen_hud_message"), asks && age > SHOWS ? "OBJECTIVE" : "NEW OBJECTIVE", middle, y, 0.85f, 0.0f, 0.0f, 0xFF000000 | STORYS, alpha);
        // It is written out as one watches.
        String says = asks ? goal : goal.substring(0, Math.min(goal.length(), (int) (age * 42.0f)));
        canvas.text(HudFont.of("full_screen_hud_message"), says, middle, y + 18.0f, 1.1f, 0.0f, 0.0f, 0xFFFFFFFF, alpha);
    }

    /** What somebody says, for whoever wants to read it. */
    public static void says(String who, String what, float seconds) {
        speaker = who;
        speech = what;
        begun = HaloVisor.now();
        spoken = begun + seconds + 0.6f;
    }

    /** The line of the story that is being said just now; everybody on a couch reads it on his own visor. */
    public static void reads(dev.halo3mc.client.story.Talks.Said said) {
        if (said.number() != read) {
            read = said.number();
            float left = (said.until() - System.nanoTime()) / 1.0e9f;
            if (left > 0.0f) {
                says(said.who(), said.what(), left);
            }
        }
    }

    /** Clears any currently displayed ambient subtitle (used when a cutscene takes over). */
    public static void clearSubtitle() {
        speaker = "";
        speech = "";
        spoken = -100.0f;
    }

    /** Active formatted subtitle line for live cutscenes, or empty when nobody is speaking. */
    public static String activeSubtitle() {
        if (speech.isEmpty() || HaloVisor.now() > spoken) {
            return "";
        }
        return page((speaker.isEmpty() ? "" : speaker + ": ") + speech, (HaloVisor.now() - begun) / Math.max(0.1f, spoken - 0.6f - begun));
    }

    /** As much as anybody reads at a glance: three lines. */
    private static final int PAGE = 200;

    /** What a long speech is at after such a share of its time: whole sentences, never more than fits on one page. */
    static String page(String all, float share) {
        java.util.List<String> pages = pages(all);
        float at = Math.clamp(share, 0.0f, 0.9999f) * pages.stream().mapToInt(String::length).sum();
        for (String page : pages) {
            at -= page.length();
            if (at < 0.0f) {
                return page;
            }
        }
        return pages.getLast();
    }

    static java.util.List<String> pages(String all) {
        int many = (all.length() + PAGE - 1) / PAGE;
        java.util.List<String> out = new java.util.ArrayList<>();
        StringBuilder page = new StringBuilder();
        for (String sentence : all.split("(?<=[.?!])\\s+")) {
            // Pages of about the same length, so that none is gone before it is read.
            if (!page.isEmpty() && (page.length() + 1 + sentence.length() > PAGE || many > 1 && page.length() >= all.length() / many)) {
                out.add(page.toString());
                page.setLength(0);
            }
            page.append(page.isEmpty() ? "" : " ").append(sentence);
        }
        out.add(page.toString());
        return out;
    }

    /** Whether there is something large to read, which everything else makes room for. */
    static boolean speaks() {
        float age = HaloVisor.now() - titled;
        return age >= 0.0f && age < COMES + STAYS + GOES;
    }

    public static void foe(FrontierNet.Foe now) {
        if (foe == null || !foe.name().equals(now.name()) || HaloVisor.now() - seen > 3.0f) {
            life = lag = now.health();
            guard = now.shield();
        }
        foe = now;
        seen = HaloVisor.now();
    }

    /** Whoever has a name has it over the field, with what is left of him under it. */
    private static void foe(HudCanvas canvas, HudFile.Skin skin, float now, float dt) {
        float since = now - seen;
        if (foe == null || since < 0.0f || since > 2.0f || HaloVisor.now() - titled < COMES + STAYS) {
            return;
        }
        float ease = Math.min(1.0f, dt * 9.0f);
        life += (foe.health() - life) * ease;
        guard += (foe.shield() - guard) * ease;
        lag = Math.max(life, lag - dt * 0.35f);
        float alpha = Math.clamp((2.0f - since) / 0.6f, 0.0f, 1.0f), middle = canvas.wide * 0.5f, y = HudFile.HIGH * 0.165f, half = 150.0f;
        int red = skin.colour("navpt_enemy"), blue = skin.colour("highlight");
        canvas.text(HudFont.of("full_screen_hud_message"), foe.name().toUpperCase(java.util.Locale.ROOT), middle, y - 17.0f, 1.05f, 0.0f, 0.0f, 0xFF000000 | blue, alpha);
        bar(canvas, middle - half - 1.5f, y - 1.5f, middle + half + 1.5f, y + 7.5f, 0x101820, alpha * 0.45f);
        bar(canvas, middle - half, y, middle - half + 2.0f * half * lag, y + 6.0f, 0xFFFFFF, alpha * 0.35f);
        bar(canvas, middle - half, y, middle - half + 2.0f * half * life, y + 6.0f, red, alpha * 0.95f);
        if (foe.shield() >= 0.0f && guard > 0.004f) {
            bar(canvas, middle - half, y - 5.0f, middle - half + 2.0f * half * guard, y - 2.5f, blue, alpha * 0.95f);
        }
    }

    public static void taking(FrontierNet.Taking now) {
        taking = now;
        told = HaloVisor.now();
    }

    /** Letters that go into one line. */
    private static final int LONG = 72;

    /** Cut into lines of about the same length. */
    static java.util.List<String> broken(String all) {
        int many = (all.length() + LONG - 1) / LONG, each = many == 0 ? LONG : Math.min(LONG, all.length() / many + 8);
        java.util.List<String> out = new java.util.ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : all.split(" ")) {
            if (!line.isEmpty() && line.length() + 1 + word.length() > each) {
                out.add(line.toString());
                line.setLength(0);
            }
            line.append(line.isEmpty() ? "" : " ").append(word);
        }
        out.add(line.toString());
        return out;
    }

    private static void bar(HudCanvas canvas, float x0, float y0, float x1, float y1, int colour, float alpha) {
        canvas.quad(null, false, TO.identity(), 0.0f, x0, y0, x1, y1, 0.0f, 0.0f, 1.0f, 1.0f, PAINT.set(HudCanvas.Kind.SOLID, alpha, 0xFF000000 | colour));
    }

    static void draw(HudCanvas canvas, HudFile.Skin skin, float now, float dt) {
        foe(canvas, skin, now, dt);
        goal(canvas, now);
        int colour = 0xFF000000 | skin.colour("highlight");
        float middle = canvas.wide * 0.5f;
        float age = now - titled;
        if (age >= 0.0f && age < COMES + STAYS + GOES) {
            float alpha = Math.min(1.0f, Math.min(age / COMES, (COMES + STAYS + GOES - age) / GOES));
            float y = HudFile.HIGH * 0.235f;
            canvas.text(HudFont.of("title"), title, middle, y, 0.9f, 0.0f, 0.0f, colour, alpha);
            // Halo's titles open from the middle.
            float open = Math.min(1.0f, age / (COMES * 1.4f)) * 190.0f;
            bar(canvas, middle - open, y + 19.0f, middle + open, y + 20.2f, colour, alpha * 0.7f);
            canvas.text(HudFont.of("full_screen_hud_message"), line, middle, y + 34.0f, 1.0f, 0.0f, 0.0f, colour, alpha * 0.9f);
        }
        if (now < spoken) {
            float alpha = Math.min(1.0f, (spoken - now) / 0.3f);
            java.util.List<String> lines = broken(activeSubtitle());
            for (int i = 0; i < lines.size(); i++) {
                canvas.text(HudFont.of("subtitle"), lines.get(i), middle, HudFile.HIGH * 0.79f + (i - lines.size() + 1) * 15.0f, 1.0f, 0.0f, 0.0f, 0xFFFFFF, alpha);
            }
        }
        float since = now - told;
        if (taking == null || since < 0.0f || since > 1.2f) {
            share = 0.0f;
            return;
        }
        share += (taking.share() - share) * Math.min(1.0f, dt * 6.0f);
        float alpha = Math.clamp((1.2f - since) / 0.4f, 0.0f, 1.0f), y = HudFile.HIGH * 0.335f;
        int paint = 0xFF000000 | skin.colour(taking.contested() ? "navpt_enemy" : "navpt_normal");
        String say = taking.contested() ? "Contested" : taking.share() > 0.0f ? "Securing " + taking.where() : "Hold the middle to secure " + taking.where();
        canvas.text(HudFont.of("full_screen_hud_message"), say, middle, y - 14.0f, 1.0f, 0.0f, 0.0f, colour, alpha);
        bar(canvas, middle - WIDE * 0.5f - 1.5f, y - 1.5f, middle + WIDE * 0.5f + 1.5f, y + HIGH + 1.5f, 0x101820, alpha * 0.45f);
        if (share > 0.004f) {
            bar(canvas, middle - WIDE * 0.5f, y, middle - WIDE * 0.5f + WIDE * share, y + HIGH, paint, alpha * 0.9f);
        }
    }
}
