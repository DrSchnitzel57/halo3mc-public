package dev.halo3mc.client.input;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How the sticks feel, and what the buttons do. */
class GamepadTest {
    @Test
    void innerDeadzoneZerosSmallDrift() {
        float[] zero = Gamepad.shapeStick(0.08f, -0.09f);
        assertEquals(0.0f, zero[0], 1e-6f);
        assertEquals(0.0f, zero[1], 1e-6f);
    }

    @Test
    void outerEdgeClampsCleanlyAndResponseIsMonotonic() {
        float prev = 0.0f;
        for (int i = 2; i <= 10; i++) {
            float raw = i * 0.1f;
            float[] shaped = Gamepad.shapeStick(raw, 0.0f);
            assertTrue(shaped[0] >= prev, "response must be monotonic at raw=" + raw);
            assertTrue(shaped[0] <= 1.0001f, "response must clamp at 1.0");
            prev = shaped[0];
        }
        assertEquals(1.0f, Gamepad.shapeStick(1.0f, 0.0f)[0], 1e-5f);
        float[] diag = Gamepad.shapeStick(1.0f, 1.0f);
        assertEquals(1.0f, (float) Math.hypot(diag[0], diag[1]), 1e-5f);
    }

    @Test
    void walkingIsAsFastAsTheStickIsFarOut() {
        assertEquals(0.0f, (float) Math.hypot(Gamepad.shapeWalk(0.1f, 0.0f)[0], Gamepad.shapeWalk(0.1f, 0.0f)[1]), 1e-6f);
        assertEquals(0.5f, Gamepad.shapeWalk(0.545f, 0.0f)[0], 1e-3f);
        assertEquals(1.0f, Gamepad.shapeWalk(0.0f, 1.0f)[1], 1e-5f);
    }

    @Test
    void theOtherGunIsTheNextPlaceWithSomethingInIt() {
        assertEquals(1, Gamepad.next(0, 1, i -> i < 2));
        assertEquals(0, Gamepad.next(1, 1, i -> i < 2));
        assertEquals(7, Gamepad.next(0, -1, i -> i == 7 || i == 3));
        assertEquals(4, Gamepad.next(4, 1, i -> i == 4), "with one gun it stays");
    }

    @Test
    void noActEverLosesItsButton() {
        PadSettings some = new PadSettings();
        some.put(Act.JUMP, Act.MELEE.usual);
        assertEquals(Act.MELEE.usual, some.button(Act.JUMP));
        assertEquals(Act.JUMP.usual, some.button(Act.MELEE));
        assertEquals(Act.values().length, java.util.Arrays.stream(Act.values()).map(some::button).distinct().count());

        some.inverted = true;
        some.speed = 1.8f;
        PadSettings again = new PadSettings();
        again.read(some.written());
        assertEquals(some.written(), again.written());
    }

    @Test
    void whatMakesNoSenseInTheFileIsLeftAsItWas() {
        PadSettings some = new PadSettings();
        some.read(com.google.gson.JsonParser.parseString("{\"speed\": 900, \"buttons\": {\"jump\": 512}}").getAsJsonObject());
        assertEquals(4.0f, some.speed);
        assertEquals(Act.JUMP.usual, some.button(Act.JUMP));
    }

    /** A mixin that finds nothing stops the game from starting, and no compiler says so. */
    @Test
    void whatTheControllerReachesIntoIsStillThere() throws ReflectiveOperationException {
        assertEquals(int.class, net.minecraft.client.KeyMapping.class.getDeclaredField("clickCount").getType());
        assertEquals(double.class, net.minecraft.client.MouseHandler.class.getDeclaredField("xpos").getType());
        assertEquals(double.class, net.minecraft.client.MouseHandler.class.getDeclaredField("ypos").getType());
        net.minecraft.client.player.KeyboardInput.class.getDeclaredMethod("tick");
        net.minecraft.client.MouseHandler.class.getDeclaredMethod("onButton", long.class, net.minecraft.client.input.MouseButtonInfo.class, int.class);
        net.minecraft.client.KeyboardHandler.class.getDeclaredMethod("keyPress", long.class, int.class, net.minecraft.client.input.KeyEvent.class);
    }

    /** One that nobody has a list for: enough sticks and buttons, or it is a mouse that says it is a controller. */
    @Test
    void strangersGetTheUsualButtons() {
        assertEquals(null, Pads.usual(2, 20, 1));
        assertEquals(null, Pads.usual(6, 5, 0));
        assertTrue(Pads.usual(6, 10, 1).contains("x:b2,") && Pads.usual(6, 10, 1).contains("dpup:h0.1"));
        assertTrue(Pads.usual(6, 15, 1).contains("x:b3,") && Pads.usual(6, 15, 1).contains("start:b11,"));
    }
}
