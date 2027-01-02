package dev.halo3mc.client.match;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.halo3mc.client.film.Reel;
import dev.halo3mc.client.film.act.Screenplay;
import java.util.Collections;
import org.junit.jupiter.api.Test;

/** However many there are, what they do before and after a match can be read, and lasts no longer than there is time for. */
class CurtainTest {
    @Test
    void anyNumberOfPeople() {
        for (int many = 1; many <= 4; many++) {
            for (boolean after : new boolean[] {false, true}) {
                var cast = Collections.nCopies(many, "masterchief holds assault_rifle paint 0");
                Reel made = Screenplay.read("curtain", "", Curtain.script(cast, Curtain.places(many, p -> true), after, 4.3), p -> null);
                double seconds = made.scenes.getFirst().frames() / (double) Reel.RATE;
                assertEquals(after ? 6.4 : 4.3, seconds, 0.35, many + " " + after);
                assertEquals(many, made.scenes.getFirst().actors().size());
            }
        }
    }
}
