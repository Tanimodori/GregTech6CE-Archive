package gregtech.core;

import gregtech.content.recipe.SourceDecompositionData;
import java.util.Objects;
import static gregtech.content.recipe.SourceDecompositionRules.*;

/**
 * Source-literal decomposition quantity/phase contracts, without Minecraft or reflection.
 * Original Loader_Recipes_Decomp49-52 uses the component's own target amount and floors outputs;
 * lines58-78 independently try liquid/gas and ceil inputs; lines80-97 preserve Glowstone dust.
 * Native raw-map/holder/foreign-form checks remain separate from these pure contracts.
 */
public final class SourceDecompositionContracts {
    private static int assertions;
    private SourceDecompositionContracts() {}

    private static void eq(Object expected, Object actual, String message) {
        assertions++;
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError(message + ": expected=" + expected + " actual=" + actual);
        }
    }

    private static void check(boolean value, String message) {
        assertions++;
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        long u = SOURCE_U;
        // Real overflowing source amounts include Sugilite36U, AluminiumAlloy45U,
        // DamascusSteel50U and HSLASpringSteel45U. Do not narrow material units to fluid int.
        for (long n : new long[]{1, 21, 22, 36, 45, 50, 64}) {
            eq(n * u, units(n * u, u, u, false), "identity in long material units " + n);
        }
        eq(29189160000L, units(45 * u, u, u, false), "45U must not pass through int");
        eq(1L, units(3, 2, 1, false), "output floor");
        eq(2L, units(3, 2, 1, true), "input ceiling");
        eq(-1L, units(Long.MAX_VALUE, 1, 2, false), "unrepresentable long rejected");
        eq(0L, units(0, 1, 144, true), "zero remains zero");
        eq(-1L, units(-1, 1, 144, true), "negative input rejected");

        var liquid144 = new Binding("source-liquid", u, 144);
        var gas1000 = new Binding("source-gas", u, 1000);
        eq(144, fluidAmount(liquid144, u, false), "liquid unit");
        eq(1000, fluidAmount(gas1000, u, false), "gas unit is not changed to molten scale");
        eq(0, fluidAmount(liquid144, u / 1000, false), "fluid output floor");
        eq(1, fluidAmount(liquid144, u / 1000, true), "fluid input ceiling");
        eq(-1, fluidAmount(gas1000, Long.MAX_VALUE, false), "fluid int bound applied separately");

        var boundary = new Thermal(1, "boundary", 293, 294, 295, liquid144, gas1000, null);
        eq(null, ambient(boundary, 292), "below melting point");
        eq(liquid144, ambient(boundary, 293), "melting threshold inclusive");
        eq(gas1000, ambient(boundary, 294), "boiling threshold inclusive");
        eq(null, ambient(boundary, 295), "absent selected plasma never falls to gas/liquid");
        eq(null, ambient(SourceDecompositionData.thermal(4000, "Magic"), 293),
                "Magic selects absent plasma, not optional mana liquid");
        eq(144, fluidAmount(ambient(SourceDecompositionData.thermal(800, "Mercury"), 293), u, false),
                "source Mercury144mB/U");
        eq(576, fluidAmount(SourceDecompositionData.input(8620, "Brass").liquid(), 4 * u, true),
                "source Brass4U");
        eq(144, fluidAmount(SourceDecompositionData.input(8001, "Glass").liquid(), u, true),
                "source Glass1U");
        eq(1440, fluidAmount(SourceDecompositionData.input(8333, "Redstone").liquid(), 10 * u, true),
                "source Redstone10U");
        eq(null, SourceDecompositionData.input(8620, "Other"), "same id, different name is unknown");
        eq(null, SourceDecompositionData.input(9999, "Brass"), "same name, different id is unknown");

        var glowstone = SourceDecompositionData.input(8341, "Glowstone");
        eq(1440, fluidAmount(glowstone.liquid(), 10 * u, true), "independent Glowstone liquid scale");
        eq(2500, fluidAmount(glowstone.gas(), 10 * u, true), "conditional Glowstone gas scale");
        check(glowstone.keepDust(), "source Glowstone re-registration exception");
        check(!solidFallback(true, false, false), "liquid suppresses ordinary dust");
        check(!solidFallback(false, true, false), "gas suppresses ordinary dust");
        check(solidFallback(false, false, false), "absent phases allow dust");
        check(solidFallback(true, true, true), "Glowstone keeps dust with both fluid phases");
        eq(null, SourceDecompositionData.input(8622, "AluminiumAlloy").liquid(),
                "source default NONE despite an extra port molten-alloy holder");

        // A targets B at2U; B itself targets C at3U. These factors must not be interchangeable.
        // The Minecraft producer must supply A's own factor and one-hop B identity.
        long componentAmount = 5 * u, componentTargetAmount = 2 * u, targetOwnTargetAmount = 3 * u;
        eq(10 * u, units(componentAmount, u, componentTargetAmount, false), "component-own target factor");
        check(units(componentAmount, u, componentTargetAmount, false)
                        != units(componentAmount, u, targetOwnTargetAmount, false),
                "component-own factor differs from second-hop target factor");
        System.out.println("SourceDecompositionContracts: " + assertions + " assertions passed");
    }
}
