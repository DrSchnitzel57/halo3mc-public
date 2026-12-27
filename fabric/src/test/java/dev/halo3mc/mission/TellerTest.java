package dev.halo3mc.mission;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TellerTest {
    private static final class Heard implements Teller.World {
        final List<String> all = new ArrayList<>();
        int living = 3;

        @Override
        public Object call(String word, List<Object> told, UUID by, String in, long since) {
            switch (word) {
                case "living" -> {
                    return (double) living;
                }
                case "go" -> {
                    if (since < 5) {
                        return Teller.AGAIN;
                    }
                }
                default -> { }
            }
            all.add(word + told);
            return null;
        }

        @Override
        public void broken(String script, RuntimeException why) {
            throw why;
        }
    }

    private static Teller tell(String text, Heard heard) {
        return new Teller(new Script(text), heard, 1);
    }

    private static void ticks(Teller t, int n) {
        for (int i = 0; i < n; i++) {
            t.tick();
        }
    }

    @Test
    void sleepsInHalosTimeAndDoesOneThingAfterTheOther() {
        Heard heard = new Heard();
        Teller t = tell("(script startup main (say 1) (sleep 30) (say 2) (say (+ 1 2)))", heard);
        t.tick();
        assertEquals(List.of("say[1.0]"), heard.all);
        ticks(t, 19);
        assertEquals(1, heard.all.size(), "a second is 30 of Halo's ticks and 20 of ours");
        ticks(t, 2);
        assertEquals(List.of("say[1.0]", "say[2.0]", "say[3.0]"), heard.all);
    }

    @Test
    void waitsUntilSomethingIsSo() {
        Heard heard = new Heard();
        Teller t = tell("(script startup main (sleep_until (<= (living) 0) 1) (say done) (sleep_until (<= (living) -1) 1 60) (say late))", heard);
        ticks(t, 50);
        assertTrue(heard.all.isEmpty());
        heard.living = 0;
        ticks(t, 2);
        assertEquals(List.of("say[done]"), heard.all);
        ticks(t, 45);
        assertEquals(List.of("say[done]", "say[late]"), heard.all);
    }

    @Test
    void choosesAndCounts() {
        Heard heard = new Heard();
        Teller t = tell("""
                (global short n 0)
                (global boolean open false)
                (script static short twice (* n 2))
                (script static void (greet (ai who) (short times)) (say who times))
                (script startup main
                    (set n 4)
                    (if (and (= n 4) (not open)) (begin (say yes) (set open true)) (say no))
                    (if open (say (twice)))
                    (cond ((= n 1) (say one)) ((> n 3) (say many) (say more)) (true (say none)))
                    (greet squad/leader 2)
                    (or (= n 4) (say never)))
                """, heard);
        t.tick();
        assertEquals(List.of("say[yes]", "say[8.0]", "say[many]", "say[more]", "say[squad/leader, 2.0]"), heard.all);
        assertEquals(4.0, t.known("n"));
    }

    @Test
    void wakesOthersOnceAndEndsThem() {
        Heard heard = new Heard();
        Teller t = tell("""
                (script dormant other (sleep 3) (say other) (sleep_until false 1) (say never))
                (script continuous always (sleep 30) (say again))
                (script startup main (wake other) (wake other) (sleep 60) (sleep_forever always) (sleep_forever other))
                """, heard);
        ticks(t, 200);
        assertEquals(1, heard.all.stream().filter(s -> s.startsWith("say[other")).count());
        assertFalse(heard.all.contains("say[never]"));
        long again = heard.all.stream().filter(s -> s.equals("say[again]")).count();
        assertTrue(again >= 1 && again <= 2, "it was put to sleep after two seconds: " + again);
        assertTrue(t.going().isEmpty());
    }

    @Test
    void somebodyFollowsAScriptUntilHeGetsAnother() {
        Heard heard = new Heard();
        Teller t = tell("(script command_script a (go there) (say there) (sleep_forever)) (script command_script b (say b))", heard);
        UUID who = new UUID(1, 2);
        t.act(who, "a");
        ticks(t, 8);
        assertEquals(List.of("go[there]", "say[there]"), heard.all);
        assertEquals("a", t.acts(who));
        t.act(who, "b");
        ticks(t, 2);
        assertEquals("say[b]", heard.all.getLast());
        assertEquals(null, t.acts(who));
    }

    @Test
    void goesOnWhereItWasAnotherDay() {
        String text = """
                (global short n 0)
                (script static void (count (short to)) (sleep_until (begin (set n (+ n 1)) (say n) (>= n to)) 3))
                (script dormant main (count 6) (say end))
                (script startup first (wake main))
                """;
        Heard heard = new Heard();
        Teller one = tell(text, heard);
        ticks(one, 7);
        String kept = one.kept().toString();
        int before = heard.all.size();
        assertTrue(before > 1 && before < 6, "" + heard.all);
        Teller other = tell(text, heard);
        assertTrue(other.resume(JsonParser.parseString(kept).getAsJsonObject()));
        ticks(other, 40);
        assertEquals(List.of("say[1.0]", "say[2.0]", "say[3.0]", "say[4.0]", "say[5.0]", "say[6.0]", "say[end]"), heard.all);
        assertFalse(tell("(script startup first (say x))", heard).resume(JsonParser.parseString(kept).getAsJsonObject()));
    }
}
