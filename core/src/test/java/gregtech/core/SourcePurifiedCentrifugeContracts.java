package gregtech.core;
import gregtech.content.recipe.SourcePurifiedCentrifugePlan;

import gregtech.internal.recipe.RecipeChanceRules;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import static gregtech.content.recipe.SourcePurifiedCentrifugePlan.*;

/**
 * Independent source-literal expected rows, no production expected-row generator.
 * Original Ores464-470/W468-474 are the reference. Test literals intentionally do not invoke
 * planner arithmetic to construct expected durations, chances, counts or fluid quantities.
 * Standalone assertion harness: no Gradle/JUnit/Minecraft dependency.
 */
public final class SourcePurifiedCentrifugeContracts {
    private static int assertions;
    private static final class Fixture implements Resolver<String> {
        final Map<String, FormResult> forms = new HashMap<>();
        final Map<String, Environment> environments = new HashMap<>();
        Fixture form(String material, Form form, FormResult result) {
            forms.put(material + "/" + form, result); return this;
        }
        Fixture fluid(String material, String binding, long mb) {
            environments.put(material, Environment.fluid(binding, 648648000L, mb)); return this;
        }
        @Override public FormResult form(String material, Form form) {
            return forms.getOrDefault(material + "/" + form, FormResult.present("native:" + material + "/" + form));
        }
        @Override public Environment environment(String material, int kelvin) {
            eq(293, kelvin, "source ambient query");
            return environments.getOrDefault(material, Environment.item("source-known-solid-or-unavailable-fluid"));
        }
    }
    private static Request<String> request(int quality, String... byproducts) {
        return new Request<>("A", true, false, false, quality, List.of(byproducts));
    }
    private static Outcome<String> planned(Fixture f, int quality, String... byproducts) {
        var outcome = plan(request(quality, byproducts), f);
        eq(Status.PLANNED, outcome.status(), "plan exists");
        eq(2, outcome.variants().size(), "exact whole/tiny pair");
        return outcome;
    }
    private static void eq(Object expected, Object actual, String message) {
        assertions++;
        if (!Objects.equals(expected, actual)) throw new AssertionError(message + ": expected=" + expected + " actual=" + actual);
    }
    private static List<String> materials(Outcome<String> o) {
        return o.variants().get(0).rawItemSlots().stream().map(ItemSlot::material).toList();
    }
    private static void sourceLiteralWholeTiny() {
        var out = planned(new Fixture(), 0, "B", "C", "D");
        var whole = out.variants().get(0); var tiny = out.variants().get(1);
        eq(Form.PURIFIED, whole.inputForm(), "whole input"); eq(Form.PURIFIED_TINY, tiny.inputForm(), "tiny input");
        eq(1, whole.inputCount(), "whole input count"); eq(1, tiny.inputCount(), "tiny input count");
        eq(16L, whole.nativeRecipePower(), "RU/native recipe power, not EU"); eq(16L, tiny.nativeRecipePower(), "tiny power");
        eq(144L, whole.duration(), "literal whole work q0"); eq(16L, tiny.duration(), "literal tiny work q0");
        eq(List.of("A", "B", "C", "D"), materials(out), "source byproduct order");
        eq(List.of(9, 9, 9, 9), whole.rawItemSlots().stream().map(ItemSlot::count).toList(), "whole tiny-form counts");
        eq(List.of(1, 1, 1, 1), tiny.rawItemSlots().stream().map(ItemSlot::count).toList(), "tiny counts");
        eq(List.of(Form.REFINED_TINY, Form.REFINED_TINY, Form.REFINED_TINY, Form.REFINED_TINY),
                whole.rawItemSlots().stream().map(ItemSlot::selectedForm).toList(), "never whole refined/dust");
        eq(List.of(10000L, 1000L, 1000L, 1000L), whole.rawChances(), "source literal chances");
        eq(List.of(10000L, 1000L, 1000L, 1000L), tiny.rawChances(), "tiny chances not divided again");
        eq(List.of(), whole.fluidOutputs(), "all solid"); eq(List.of(), tiny.fluidOutputs(), "all solid tiny");
    }
    private static void sourceLiteralQualityTable() {
        // Independent Ores469/470 arithmetic literals, not values obtained from planner APIs.
        long[][] expected = {{0,144,16}, {2,432,48}, {3,576,64}, {4,720,80}, {15,2304,256}};
        for (long[] row : expected) {
            var out = planned(new Fixture(), (int) row[0], "B", "C", "D");
            eq(row[1], out.variants().get(0).duration(), "literal whole quality " + row[0]);
            eq(row[2], out.variants().get(1).duration(), "literal tiny quality " + row[0]);
        }
    }
    private static void orderedListAndIndependentSelfFallback() {
        eq(List.of("A", "A", "A", "A"), materials(planned(new Fixture(),0)), "empty list self at all slots");
        eq(List.of("A", "B", "A", "A"), materials(planned(new Fixture(),0,"B")), "size1 no repeat last B");
        eq(List.of("A", "B", "C", "A"), materials(planned(new Fixture(),0,"B","C")), "size2 third is self");
        eq(List.of("A", "B", "C", "D"), materials(planned(new Fixture(),0,"B","C","D")), "size3");
        eq(List.of("A", "B", "C", "D"), materials(planned(new Fixture(),0,"B","C","D","ignored-E")), "only first3");
        var repeated = planned(new Fixture(),0,"B","B","B");
        eq(List.of(false,false,false), repeated.chosen().stream().map(Chosen::selfFallback).toList(), "explicit repeats not fallback");
        eq(List.of("source-output-slot-0", "source-output-slot-1", "source-output-slot-2", "source-output-slot-3"),
                repeated.variants().get(0).rawItemSlots().stream().map(ItemSlot::sourceSlotIdentity).toList(),
                "four distinct raw source slot identities, not one RNG trial per slot");
        eq(4, repeated.variants().get(0).compactedItemsWithChances().size(), "duplicates retained");
        eq(List.of(false,true,true), planned(new Fixture(),0,"B").chosen().stream().map(Chosen::selfFallback).toList(), "fallback flags");
    }
    private static void sourcePerUnitRepeatedRolls() {
        var slots = planned(new Fixture(),0,"B","B","B").variants().get(0).compactedItemsWithChances();
        // Original Recipe749-772 / W970-993: one random decision per output UNIT,
        // not one all-or-nothing decision for each count9 slot. Exercise the actual port core
        // RecipeChanceRules compiled read-only; this is not a Minecraft/native GameTest.
        int[] draws = {999,999,999,999,999,999,999,999,999,
                       1000,1000,1000,1000,1000,1000,1000,1000,1000,
                       0,0,0,0,0,0,0,0,0};
        int[] calls = {0};
        var emitted = new java.util.ArrayList<Long>();
        for (var slot : slots) if (slot.sourceSlot() != 0) {
            emitted.add(RecipeChanceRules.rollOutputCount(slot.count(),(int)slot.chance(),1,bound -> {
                eq(10000,bound,"literal source chance denominator");
                return draws[calls[0]++];
            }));
        }
        eq(27,calls[0],"three count9 side outputs require27 unit draws");
        eq(List.of(9L,0L,9L),emitted,"source per-unit outcomes by retained slot");
        eq(18L,emitted.stream().mapToLong(Long::longValue).sum(),"literal18 successes from27 draws");

        // Same item + same chance may aggregate to count27 without changing the total-count
        // distribution: sum of3 Binomial(9,.1) is Binomial(27,.1). It changes raw slot layout,
        // however, so preserving source multiplicity is separate from probability equivalence.
        calls[0] = 0;
        long aggregated = RecipeChanceRules.rollOutputCount(27,1000,1,bound -> draws[calls[0]++]);
        eq(18L,aggregated,"same-chance aggregation has same total for this27-draw stream");
        eq(27,calls[0],"aggregated stack still rolls each unit");
        calls[0] = 0;
        long parallel = RecipeChanceRules.rollOutputCount(9,1000,2,bound -> {
            calls[0]++; return calls[0] <= 9 ? 999 : 1000;
        });
        eq(9L,parallel,"two-process count9 produces9successes of18 unit draws");
        eq(18,calls[0],"parallel outputCount times processCount draws");
        calls[0] = 0;
        eq(18L,RecipeChanceRules.rollOutputCount(9,10000,2,bound -> {calls[0]++; return 9999;}),
                "guaranteed main output count times processCount");
        eq(0,calls[0],"guaranteed main uses no stochastic draw");
    }
    private static void oneFluidAndChanceAlignment() {
        var f = new Fixture().fluid("B", "source:mercury", 144);
        var out = planned(f,0,"B","C","D"); var whole = out.variants().get(0); var tiny = out.variants().get(1);
        eq(false, whole.rawItemSlots().get(1).present(), "fluid suppresses exactly its own item");
        eq(4, whole.sourceTrimmedItemSlots().size(), "interior null retained by source");
        eq(List.of(0,2,3), whole.compactedItemsWithChances().stream().map(ItemSlot::sourceSlot).toList(), "safe compaction keeps roles");
        eq(List.of(10000L,1000L,1000L), whole.compactedItemsWithChances().stream().map(ItemSlot::chance).toList(), "chance follows its item");
        eq(List.of(18), whole.fluidOutputs().stream().map(FluidOutput::millibuckets).toList(), "144 unit whole is18");
        eq(List.of(2), tiny.fluidOutputs().stream().map(FluidOutput::millibuckets).toList(), "144 unit tiny is2");
        eq(1, whole.fluidOutputs().get(0).sourceSlot(), "fluid slot preserved and no chance field");
        var last = planned(new Fixture().fluid("D","source:last",1000),0,"B","C","D").variants().get(0);
        eq(3, last.sourceTrimmedItemSlots().size(), "source trims trailing null item");
        eq(4, last.rawChances().size(), "source raw chance vector remains four");
    }
    private static void threeFluidUnitRatiosAndRepeatedFluidSlots() {
        var f = new Fixture().fluid("B","source:144",144).fluid("C","source:250",250).fluid("D","source:1000",1000);
        var out = planned(f,3,"B","C","D");
        eq(List.of(18,36,126), out.variants().get(0).fluidOutputs().stream().map(FluidOutput::millibuckets).toList(),
                "ceil U72 first then9: not18/32/125");
        eq(List.of(2,4,14), out.variants().get(1).fluidOutputs().stream().map(FluidOutput::millibuckets).toList(), "literal tiny ratios");
        eq(1, out.variants().get(0).sourceTrimmedItemSlots().size(), "only primary item when3fluids");
        var repeats = planned(new Fixture().fluid("A","source:same-fluid",1000),0);
        eq(List.of(126,126,126), repeats.variants().get(0).fluidOutputs().stream().map(FluidOutput::millibuckets).toList(),
                "three same-fluid outputs remain separate unconditional source slots");
        eq(List.of(1,2,3), repeats.variants().get(0).fluidOutputs().stream().map(FluidOutput::sourceSlot).toList(), "fluid multiplicity");
        var zero = planned(new Fixture().fluid("B","source:zero",0),0,"B","C","D");
        eq(0, zero.variants().get(0).fluidOutputs().size(), "FL.zero suppresses zero-volume fluid");
        eq(true, zero.variants().get(0).rawItemSlots().get(1).present(), "known zero fluid selects item fallback");
    }
    private static void sourceTinyFallbackAndMissingSlots() {
        var f = new Fixture().form("A",Form.REFINED_TINY,FormResult.absent())
                .form("B",Form.REFINED_TINY,FormResult.absent());
        var out = planned(f,0,"B","C","D");
        eq(Form.DUST_TINY, out.variants().get(0).rawItemSlots().get(0).selectedForm(), "main fallback is tiny dust");
        eq(9, out.variants().get(0).rawItemSlots().get(0).count(), "main fallback does not become whole dust1");
        eq(Form.DUST_TINY, out.variants().get(0).rawItemSlots().get(1).selectedForm(), "side fallback same tiny form");
        eq(1, out.variants().get(1).rawItemSlots().get(1).count(), "tiny side fallback count");
        f.form("B",Form.DUST_TINY,FormResult.absent());
        var missing = planned(f,0,"B","C","D").variants().get(0);
        eq(false, missing.rawItemSlots().get(1).present(), "missing side output is a null slot, not recipe rejection");
        eq(List.of(0,2,3), missing.compactedItemsWithChances().stream().map(ItemSlot::sourceSlot).toList(), "missing output compaction");
        f.form("A",Form.DUST_TINY,FormResult.absent());
        var noMain = planned(f,0,"B","C","D").variants().get(0);
        eq(false, noMain.rawItemSlots().get(0).present(), "dust gate does not invent dustTiny");
        eq(List.of(1000L,1000L), noMain.compactedItemsWithChances().stream().map(ItemSlot::chance).toList(),
                "missing main never promotes side output to100%");
    }
    private static void sourceGatesAndUnknowns() {
        for (Form required : List.of(Form.DUST,Form.PURIFIED,Form.PURIFIED_TINY)) {
            var result = plan(request(0),new Fixture().form("A",required,FormResult.absent()));
            eq(Status.SKIPPED_SOURCE_GATE,result.status(),"actual missing required form " + required);
        }
        eq(Status.SKIPPED_SOURCE_GATE,plan(new Request<>("A",true,true,false,0,List.of()),new Fixture()).status(),"ANTIMATTER");
        eq(Status.SKIPPED_SOURCE_GATE,plan(new Request<>("A",true,false,true,0,List.of()),new Fixture()).status(),"Bedrock");
        eq(Status.SKIPPED_SOURCE_GATE,plan(new Request<>("A",false,false,false,0,List.of()),new Fixture()).status(),"invalid");
        var unknown = new Fixture(); unknown.environments.put("B",Environment.unknown("not-exported-binding"));
        eq(Status.UNRESOLVED,plan(request(0,"B"),unknown).status(),"unknown fluid is not solid/no-fluid");
        eq(Status.UNRESOLVED,plan(request(0),new Fixture().form("A",Form.REFINED_TINY,FormResult.unknown())).status(),"unknown refined not proven absent");
        eq(Status.UNRESOLVED,plan(request(16),new Fixture()).status(),"outside source bind4 range not guessed");
        var knownUnavailable = new Fixture(); knownUnavailable.environments.put("B",Environment.item("source-known-no-fluid-binding"));
        eq(Status.PLANNED,plan(request(0,"B"),knownUnavailable).status(),"known source no-binding is item fallback");
    }
    private static void registeredForeignFormsIgnoreDefaultGenerationBan() {
        // Fixture is intentionally called default-generation-disabled. Such a bit is not accepted
        // by the planner API: original source asks for registered stacks, not generation permission.
        var defaultGenerationDisabled = new Fixture()
                .form("A",Form.PURIFIED,FormResult.present("foreign:purified_a"))
                .form("A",Form.PURIFIED_TINY,FormResult.present("foreign:purified_tiny_a"))
                .form("A",Form.REFINED_TINY,FormResult.present("foreign:refined_tiny_a"));
        var out = planned(defaultGenerationDisabled,0);
        eq("foreign:purified_a",out.variants().get(0).inputBinding(),"selected foreign whole retained");
        eq("foreign:purified_tiny_a",out.variants().get(1).inputBinding(),"selected foreign tiny retained");
        eq("foreign:refined_tiny_a",out.variants().get(0).rawItemSlots().get(0).bindingKey(),"existing refined wins despite default generation");
    }
    public static void main(String[] args) {
        sourceLiteralWholeTiny(); sourceLiteralQualityTable(); orderedListAndIndependentSelfFallback();
        sourcePerUnitRepeatedRolls(); oneFluidAndChanceAlignment(); threeFluidUnitRatiosAndRepeatedFluidSlots();
        sourceTinyFallbackAndMissingSlots(); sourceGatesAndUnknowns(); registeredForeignFormsIgnoreDefaultGenerationBan();
        System.out.println("PASS SourcePurifiedCentrifugeContracts assertions=" + assertions);
    }
}
