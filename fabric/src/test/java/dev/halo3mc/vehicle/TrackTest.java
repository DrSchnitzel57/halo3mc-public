package dev.halo3mc.vehicle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Random;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;

class TrackTest {
    private static final double PACE = 0.8, TURN = 0.05;

    /** A machine that drives in a circle. */
    private static Vec3 place(double tick) {
        double r = PACE / TURN;
        return new Vec3(r * Math.sin(tick * TURN), 0.0, r * Math.cos(tick * TURN));
    }

    private static Vec3 speed(double tick) {
        return new Vec3(PACE * Math.cos(tick * TURN), 0.0, -PACE * Math.sin(tick * TURN));
    }

    /** Plays it over a line that keeps each word for {@code least} to {@code most} ticks; returns the shortest and longest step, and the worst turn. */
    private static double[] over(double least, double most) {
        Track track = new Track();
        Random chance = new Random(7);
        record Sent(double comes, long tick) {
        }
        Deque<Sent> line = new ArrayDeque<>();
        double before = 0.0;
        double shortest = 1e9, longest = 0.0, turn = 0.0;
        Vec3 was = null;
        Quaternionf had = null;
        for (int t = 0; t < 600; t++) {
            before = Math.max(before, t + least + chance.nextDouble() * (most - least)); // one after the other, as on any connection
            line.add(new Sent(before, t));
            while (!line.isEmpty() && line.peek().comes <= t) {
                long tick = line.poll().tick;
                track.heard(5000 + tick, place(tick), speed(tick), new Quaternionf().rotationY((float) (tick * TURN)), t);
            }
            if (!track.step(t) || t < 200) {
                was = track.at;
                had = new Quaternionf(track.turn);
                continue;
            }
            double step = track.at.distanceTo(was);
            shortest = Math.min(shortest, step);
            longest = Math.max(longest, step);
            turn = Math.max(turn, Math.abs(2.0 * Math.acos(Math.min(1.0, Math.abs(had.dot(track.turn)))) - TURN));
            was = track.at;
            had = new Quaternionf(track.turn);
        }
        return new double[] {shortest, longest, turn};
    }

    @Test
    void atHomeItIsWhereTheServerHasIt() {
        Track track = new Track();
        for (int t = 0; t < 50; t++) {
            track.heard(100 + t, place(t), speed(t), new Quaternionf().rotationY((float) (t * TURN)), t);
            assertTrue(track.step(t));
            assertEquals(0.0, track.at.distanceTo(place(t)), 1e-6);
        }
    }

    @Test
    void overAnUnevenLineItGoesEvenly() {
        for (double[] line : new double[][] {{0.0, 1.0}, {1.0, 2.6}, {4.0, 5.5}}) {
            double[] of = over(line[0], line[1]);
            assertTrue(of[0] > PACE * 0.7 && of[1] < PACE * 1.3, "steps from " + of[0] + " to " + of[1] + " where " + PACE + " is right, over " + line[0] + " to " + line[1]);
            assertTrue(of[2] < TURN * 0.6, "turned " + of[2] + " more or less than it should");
        }
    }

    @Test
    void whatStoppedStaysWhereItIs() {
        Track track = new Track();
        for (int t = 0; t < 20; t++) {
            track.heard(t, new Vec3(t * PACE, 0, 0), new Vec3(PACE, 0, 0), new Quaternionf(), t);
            track.step(t);
        }
        track.heard(20, new Vec3(16, 0, 0), Vec3.ZERO, new Quaternionf(), 20);
        for (int t = 20; t < 60; t++) {
            track.step(t);
            assertEquals(16.0, track.at.x, 1e-6);
        }
    }

    @Test
    void whenNothingComesItDoesNotRunAway() {
        Track track = new Track();
        for (int t = 0; t < 20; t++) {
            track.heard(t, new Vec3(t * PACE, 0, 0), new Vec3(PACE, 0, 0), new Quaternionf(), t);
        }
        for (int t = 20; t < 100; t++) {
            track.step(t);
        }
        assertTrue(track.at.x <= 19 * PACE + 3.0 * PACE + 1e-6, "it went on to " + track.at.x);
    }
}
