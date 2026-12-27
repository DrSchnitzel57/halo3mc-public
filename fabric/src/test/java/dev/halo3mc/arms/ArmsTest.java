package dev.halo3mc.arms;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.halo3mc.arms.Arms.Act;
import dev.halo3mc.arms.Arms.Weapon;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

/** How guns and shots behave, on made-up ones: what the player's own files say is left to the tests in the running game. */
class ArmsTest {
    private static final Arms ARMS = Arms.parse("""
            {"ids": {}, "whose": {}, "bodies": {}, "shakes": {}, "effects": {}, "rules": {}, "armour": [
              {"bullet": {"flesh": 1.0, "shield": 0.5}}, {"bullet": {"flesh": 1.0, "shield": 0.25}}],
             "materials": {"default_material": {}, "flesh": {"general_armor": "flesh"}, "shield": {"general_armor": "shield"},
               "thin_shield": {"parent": "shield"}, "hard": {}},
             "hurts": {"ball": {"damage_lower_bound": 4, "damage_upper_bound": [10, 10], "general_damage": "bullet"},
               "boom": {"radius": [1, 3], "damage_lower_bound": 10, "damage_upper_bound": [110, 110]}},
             "rounds": {
               "now": {"flags": ["travels_instantaneously"], "initial_velocity": 100, "final_velocity": 100, "maximum_range": 10,
                 "impact_damage": "ball.damage_effect"},
               "bolt": {"initial_velocity": 20, "final_velocity": 5, "acceleration_range": [0, 10], "maximum_range": 100},
               "ball": {"initial_velocity": 5, "final_velocity": 5, "air_gravity_scale": 1, "timer": [0.5, 0.5], "maximum_range": 500,
                 "detonation_timer_starts": "after_first_bounce", "detonation_damage": "boom.damage_effect",
                 "material_responses": [{"material_name": "default_material", "default_response": "bounce", "parallel_friction": 0.2,
                   "perpendicular_friction": 0.5}, {"material_name": "flesh", "default_response": "attach"}]}},
             "weapons": {
               "rifle": {"magazines": [{"rounds_loaded_maximum": 30, "rounds_total_initial": 90, "rounds_total_maximum": 120}],
                 "new_triggers": [{"behavior": "spew"}],
                 "barrels": [{"firing": {"rounds_per_second": [10, 10]}, "projectile": "now.projectile", "error_angle": [0.01, 0.05],
                   "firing_error": {"acceleration_time": 1, "deceleration_time": 0.5}}]},
               "burst": {"magazines": [{"rounds_loaded_maximum": 36, "rounds_total_initial": 108, "rounds_total_maximum": 108}],
                 "new_triggers": [{"behavior": "latch"}],
                 "barrels": [{"firing": {"rounds_per_second": [20, 20], "shots_per_fire": [3, 3], "fire_recovery_time": 0.3},
                   "projectile": "now.projectile"}]},
               "pump": {"magazines": [{"rounds_loaded_maximum": 6, "rounds_total_initial": 12, "rounds_total_maximum": 12, "rounds_reloaded": 1,
                   "flags": ["every_round_must_be_chambered"]}], "new_triggers": [{"behavior": "latch"}],
                 "barrels": [{"firing": {"shots_per_fire": [1, 1], "fire_recovery_time": 1.0}, "projectile": "now.projectile"}]},
               "hot": {"heat_recovery_threshold": 0.2, "overheated_threshold": 1.0, "heat_loss_per_second": 0.5,
                 "overheated_heat_loss_per_second": 0.4, "new_triggers": [{"behavior": "spew"}],
                 "barrels": [{"firing": {"rounds_per_second": [10, 10]}, "projectile": "bolt.projectile", "heat_generated_per_round": 0.2,
                   "age_generated_per_round": 0.01, "magazine": -1}]},
               "pistol": {"new_triggers": [{"behavior": "latch_autofire", "secondary_barrel": 1, "autofire": {"autofire_time": 0.2},
                   "charging": {"charging_time": 1.0, "charged_drain_rate": 0.1}}],
                 "barrels": [{"firing": {"shots_per_fire": [1, 1], "fire_recovery_time": 0.1}, "projectile": "bolt.projectile", "magazine": -1,
                   "age_generated_per_round": 0.01}, {"firing": {"shots_per_fire": [1, 1], "fire_recovery_time": 0.5},
                   "projectile": "bolt.projectile", "magazine": -1, "age_generated_per_round": 0.1}]},
               "laser": {"new_triggers": [{"behavior": "charge", "charging": {"charging_time": 2.0, "overcharged_action": "discharge"}}],
                 "barrels": [{"firing": {"shots_per_fire": [1, 1], "fire_recovery_time": 0.5}, "projectile": "now.projectile", "magazine": -1,
                   "age_generated_per_round": 0.2}]}}}
            """);

    /** What a gun did, and when. */
    private static final class Log implements Gun.Hand {
        final List<Float> at = new ArrayList<>();
        final List<Integer> barrels = new ArrayList<>();
        final List<Float> worked = new ArrayList<>();
        int empty;
        int hot;
        int cooled;
        float now;

        @Override
        public void shot(int barrel, float ago, float worked, int run, boolean opens) {
            at.add(now - ago);
            barrels.add(barrel);
            this.worked.add(worked);
        }

        @Override
        public void empty(int barrel) {
            empty++;
        }

        @Override
        public void overheated() {
            hot++;
        }

        @Override
        public void cooled() {
            cooled++;
        }
    }

    private static Weapon weapon(String name) {
        return ARMS.weapons.get(name);
    }

    private static void run(Gun gun, Log log, float seconds, float step, boolean pulled) {
        for (float t = 0.0f; t < seconds - 1e-4f; t += step) {
            log.now += step;
            gun.step(step, pulled, log);
        }
    }

    // ------------------------------------------------------------------ guns

    @Test
    void theRateOfFireDoesNotDependOnHowOftenTheGameDraws() {
        for (float step : new float[] {1.0f / 144.0f, 1.0f / 60.0f, 0.05f, 0.11f}) {
            Gun gun = new Gun(weapon("rifle"), new Random(1));
            Log log = new Log();
            run(gun, log, 2.0f, step, true);
            assertTrue(log.at.size() >= 20 && log.at.size() <= 22, step + " s a picture gave " + log.at.size() + " shots");
            for (int i = 1; i < log.at.size(); i++) {
                assertEquals(0.1f, log.at.get(i) - log.at.get(i - 1), 0.012f, "even gaps at " + step);
            }
        }
    }

    @Test
    void holdingTheTriggerSpreadsTheShotsAndLettingGoSteadiesThem() {
        Gun gun = new Gun(weapon("rifle"), new Random(1));
        Log log = new Log();
        run(gun, log, 1.2f, 0.02f, true);
        assertEquals(0.0f, log.worked.getFirst(), 0.02f);
        assertEquals(1.0f, log.worked.getLast(), 0.01f);
        run(gun, log, 0.6f, 0.02f, false);
        assertEquals(0.0f, gun.strayed(0), 0.01f);
        assertEquals(0.05f, weapon("rifle").barrels.getFirst().stray.angle(1.0f), 1e-6f);
    }

    @Test
    void aBurstIsThreeShotsAPullAndHoldingOnGivesNoMore() {
        Gun gun = new Gun(weapon("burst"), new Random(1));
        Log log = new Log();
        run(gun, log, 2.0f, 0.016f, true);
        assertEquals(3, log.at.size());
        run(gun, log, 0.1f, 0.016f, false);
        run(gun, log, 0.05f, 0.016f, true);
        run(gun, log, 0.5f, 0.016f, false);
        assertEquals(6, log.at.size(), "a short pull still fires the whole burst");
        assertEquals(30, gun.loaded);
    }

    @Test
    void anEmptyMagazineClicksOnceAndAReloadTakesOnlyWhatIsThere() {
        Gun gun = new Gun(weapon("rifle"), new Random(1));
        Log log = new Log();
        gun.loaded = 2;
        gun.spare = 5;
        run(gun, log, 2.0f, 0.016f, true);
        assertEquals(2, log.at.size());
        assertEquals(1, log.empty);
        assertTrue(gun.canReload());
        gun.fill();
        assertEquals(5, gun.loaded);
        assertEquals(0, gun.spare);
        assertFalse(gun.canReload());
        gun.bottomless = true;
        gun.fill();
        assertEquals(30, gun.loaded);
        assertEquals(0, gun.spare);
    }

    @Test
    void shellsGoInOneByOne() {
        Gun gun = new Gun(weapon("pump"), new Random(1));
        gun.loaded = 3;
        gun.fill();
        assertEquals(4, gun.loaded);
        assertEquals(5, gun.spare);
    }

    @Test
    void aGunThatOverheatsStopsUntilItIsCoolEnough() {
        Gun gun = new Gun(weapon("hot"), new Random(1));
        Log log = new Log();
        run(gun, log, 1.0f, 0.02f, true);
        assertEquals(1, log.hot);
        int fired = log.at.size();
        assertTrue(fired >= 5 && fired <= 8, "some shots get out first: " + fired);
        run(gun, log, 0.4f, 0.02f, true);
        assertEquals(fired, log.at.size(), "too hot to fire");
        run(gun, log, 1.8f, 0.02f, false);
        assertEquals(1, log.cooled);
        run(gun, log, 0.15f, 0.02f, true);
        assertTrue(log.at.size() > fired);
        assertTrue(gun.battery < 1.0f, "and every shot costs some of the battery");
    }

    @Test
    void aQuickPullFiresAndALongOneCharges() {
        Gun gun = new Gun(weapon("pistol"), new Random(1));
        Log log = new Log();
        run(gun, log, 0.05f, 0.016f, true);
        run(gun, log, 0.3f, 0.016f, false);
        assertEquals(List.of(0), log.barrels);
        run(gun, log, 1.6f, 0.016f, true);
        assertEquals(1.0f, gun.charge, 1e-4f);
        run(gun, log, 0.1f, 0.016f, false);
        assertEquals(List.of(0, 0, 1), log.barrels, "one shot at once and the charge when it is let go");
        run(gun, log, 0.6f, 0.016f, true);
        run(gun, log, 0.2f, 0.016f, false);
        assertEquals(List.of(0, 0, 1, 0), log.barrels, "half a charge is none");
    }

    @Test
    void aLaserGoesOffByItselfOnceItIsCharged() {
        Gun gun = new Gun(weapon("laser"), new Random(1));
        Log log = new Log();
        run(gun, log, 1.8f, 0.016f, true);
        assertTrue(log.at.isEmpty());
        run(gun, log, 0.1f, 0.016f, false);
        assertEquals(0.0f, gun.charge, "let go early, it starts over");
        run(gun, log, 2.1f, 0.016f, true);
        assertEquals(1, log.at.size());
        assertEquals(0.8f, gun.battery, 1e-4f);
    }

    @Test
    void aBusyHandDoesNotFire() {
        Gun gun = new Gun(weapon("rifle"), new Random(1));
        Log log = new Log();
        gun.busy = true;
        run(gun, log, 1.0f, 0.016f, true);
        assertTrue(log.at.isEmpty());
        gun.busy = false;
        run(gun, log, 0.2f, 0.016f, true);
        assertFalse(log.at.isEmpty());
    }

    // ------------------------------------------------------------------ shots

    /** A floor and nothing else. */
    private static final class Floor implements Flight.Space {
        final String material;

        Floor(String material) {
            this.material = material;
        }

        @Override
        public Flight.Contact meet(Flight f, Vec3 from, Vec3 to) {
            if (from.y < 0.0 || to.y >= 0.0) {
                return null;
            }
            double share = from.y / (from.y - to.y);
            return new Flight.Contact(share, from.lerp(to, share), new Vec3(0.0, 1.0, 0.0), ARMS.material(material), null, "", "", null, false);
        }

        @Override
        public boolean wet(Vec3 at) {
            return false;
        }
    }

    private static final class Seen implements Flight.Watcher {
        final List<Act> acts = new ArrayList<>();
        int lit;
        int bursts;

        @Override
        public void met(Flight f, Flight.Contact c, Act act, Vec3 before) {
            acts.add(act);
        }

        @Override
        public void lit(Flight f) {
            lit++;
        }

        @Override
        public void burst(Flight f, Vec3 normal) {
            bursts++;
        }
    }

    @Test
    void theSameNumbersGiveTheSameShotEverywhere() {
        Weapon rifle = weapon("rifle");
        Volley v = new Volley(rifle, 0, ARMS.rounds.get("now"), 1, 7, 0, Vec3.ZERO, new Vec3(1.0, 0.0, 0.0), 0.05f, 0.0f, 12345, 1.0f, -1, 0.0f);
        Vec3 one = v.flights().getFirst().heading;
        assertEquals(one, v.flights().getFirst().heading);
        assertTrue(Math.acos(one.dot(new Vec3(1.0, 0.0, 0.0))) <= 0.0501);
        double most = 0.0;
        for (int seed = 0; seed < 400; seed++) {
            Vec3 way = new Volley(rifle, 0, ARMS.rounds.get("now"), 1, 7, 0, Vec3.ZERO, new Vec3(1.0, 0.0, 0.0), 0.05f, 0.0f, seed, 1.0f, -1, 0.0f)
                    .flights().getFirst().heading;
            most = Math.max(most, Math.acos(Math.min(1.0, way.x)));
        }
        assertTrue(most > 0.045 && most <= 0.0501, "the whole cone is used and no more: " + most);
    }

    @Test
    void aBoltSlowsDownOverItsWayAndEndsAtItsRange() {
        Arms.Round bolt = ARMS.rounds.get("bolt");
        assertEquals(20.0f * Arms.BLOCKS, bolt.speedAfter(0.0f), 1e-3f);
        assertEquals(12.5f * Arms.BLOCKS, bolt.speedAfter(5.0f * Arms.BLOCKS), 1e-3f);
        assertEquals(5.0f * Arms.BLOCKS, bolt.speedAfter(50.0f * Arms.BLOCKS), 1e-3f);
        Flight f = new Flight(bolt, 1, new Vec3(0.0, 1000.0, 0.0), new Vec3(1.0, 0.0, 0.0));
        Seen seen = new Seen();
        for (int i = 0; i < 6000 && !f.over; i++) {
            f.step(new Floor("hard"), seen);
        }
        assertTrue(f.over);
        assertEquals(100.0f * Arms.BLOCKS, f.at.x, 0.01);
    }

    @Test
    void aBallBouncesLowerEachTimeAndGoesOffHalfASecondAfterTheFirst() {
        Flight f = new Flight(ARMS.rounds.get("ball"), 3, new Vec3(0.0, 6.0, 0.0), new Vec3(1.0, 0.0, 0.0));
        Seen seen = new Seen();
        int first = -1;
        double top = 0.0;
        int steps = 0;
        while (!f.over && steps < 2000) {
            f.step(new Floor("hard"), seen);
            steps++;
            if (first < 0 && !seen.acts.isEmpty()) {
                first = steps;
            }
            if (first >= 0) {
                top = Math.max(top, f.at.y);
            }
        }
        assertEquals(1, seen.lit);
        assertEquals(1, seen.bursts);
        assertEquals(Act.BOUNCE, seen.acts.getFirst());
        assertEquals(0.5f, (steps - first) * Flight.STEP, 0.04f);
        assertTrue(top < 6.0 * 0.5, "it does not come back up as high: " + top);
    }

    @Test
    void whatSticksStays() {
        Flight f = new Flight(ARMS.rounds.get("ball"), 3, new Vec3(0.0, 2.0, 0.0), new Vec3(0.0, -1.0, 0.0));
        Seen seen = new Seen();
        for (int i = 0; i < 120; i++) {
            f.step(new Floor("flesh"), seen);
        }
        assertEquals(List.of(Act.ATTACH), seen.acts);
        assertEquals(0.0, f.at.y, 0.05);
    }

    @Test
    void aThrowComesDownWhereItIsAimed() {
        Vec3 from = new Vec3(0.0, 2.0, 0.0);
        Vec3 to = new Vec3(9.0, 0.0, 4.0);
        double speed = 20.0;
        Vec3 v = Grenades.arc(from, to, speed, Arms.GRAVITY).scale(speed);
        Vec3 at = from;
        for (int i = 0; i < 100000 && (at.y > to.y || v.y > 0.0); i++) {
            v = v.add(0.0, -Arms.GRAVITY * 0.0005, 0.0);
            at = at.add(v.scale(0.0005));
        }
        assertTrue(at.distanceTo(to) < 0.1, "came down at " + at);
    }

    // ------------------------------------------------------------------ blows

    @Test
    void aBlastWeakensTowardsItsEdge() {
        Arms.Hurt boom = ARMS.hurts.get("boom");
        assertTrue(boom.wide());
        assertEquals(110.0f, boom.pointsAt(0.5 * Arms.BLOCKS), 1e-3f);
        assertEquals(60.0f, boom.pointsAt(2.0 * Arms.BLOCKS), 0.5f);
        assertEquals(0.0f, boom.pointsAt(3.0 * Arms.BLOCKS), 1e-3f);
    }

    @Test
    void armourDecidesWhatGetsThrough() {
        Arms.Hurt ball = ARMS.hurts.get("ball");
        assertEquals(1.0f, ARMS.share(ball, ARMS.material("flesh")), 1e-6f);
        assertEquals(0.5f, ARMS.share(ball, ARMS.material("shield")), 1e-6f);
        assertEquals(0.5f, ARMS.share(ball, ARMS.material("thin_shield")), 1e-6f, "what a material does not say, its parent does");
    }

    @Test
    void withoutAnyFilesThereIsNothingAndNothingBreaks() {
        Arms none = Arms.parse("{}");
        assertTrue(none.weapons.isEmpty());
        assertEquals("default_material", none.material("whatever").name);
        assertEquals(1.0f, none.share(ARMS.hurts.get("ball"), none.material("x")), 1e-6f);
    }
}
