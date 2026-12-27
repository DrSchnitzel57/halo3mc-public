package dev.halo3mc.gametest;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Negative control for the live-server recipe gate
 * ({@code HaloSurvivalCraftGameTest.haloRecipesLoadAndMatchOnTheLiveServer}). That cell admits the
 * loaded set only on EXACT set equality against {@code shippedRecipeIds()}, so any recipe id the
 * server loads outside the enumerated set must surface as "unexpected" and fail the cell. These
 * tests exercise that predicate with a fabricated unknown id WITHOUT touching the gate's assertion,
 * so reconciliation of the shipped set cannot silently lose its teeth.
 */
class HaloSurvivalCraftGateTest {

    private static final String PHANTOM = "definitely_not_a_shipped_recipe_xyz";
}
