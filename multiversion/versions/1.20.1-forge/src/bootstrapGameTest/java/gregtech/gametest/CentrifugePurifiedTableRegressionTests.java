package gregtech.gametest;

import com.google.gson.*;
import gregtech.api.material.GTValues;
import gregtech.content.data.MachineRecipeMaps;
import gregtech.content.data.RegisteredFluids;
import gregtech.content.recipe.*;
import gregtech.content.registry.GTFluids;
import gregtech.internal.material.*;
import gregtech.internal.recipe.*;
import gregtech.gametest.support.CentrifugePairOracleResource;
import gregtech.gametest.support.CentrifugePairOracleResource.Profile;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Read-only actual-map regression: independent frozen oracle, never a production planner. */
@GameTestHolder("gregtech_centrifuge_regression")
@PrefixGameTestTemplate(false)
public final class CentrifugePurifiedTableRegressionTests {
    // This is the oracle's historical baseline identity, NOT the current source commit.
    // Runtime fixtures are always read from this Forge test source set's classpath resource.
    private static final String FIXTURE_SHA256 = "a661a67d65f3670c8e3633c1e9dcf3a32b4fbbb5ab48acfe524cd0738b354bb3";
    private static final long FIXTURE_RAW_BYTES = 1273621L;
    private static final long FIXTURE_GZIP_BYTES = 63233L;
    private static final String FIXTURE_GZIP_SHA256 = "fb5a103f832da640f185de3a5f6f427e6c9eb0741c5320c098b25aa9893c860c";
    private static final String FIXTURE_RAW_BASELINE_COMMIT = "1f01f48a07e0a852de54d5450360ddd33a87e809";
    private static final String FIXTURE_RAW_BASELINE_MANIFEST_SHA256 = "2a6f9529154b3483183f0b487ae331f52983b56b7baeadd987266b99cd458c22";
    private static final String INDEPENDENT_RULE_MATERIAL_BASELINE_COMMIT = "2609d976c116fd31fe328e5a78b093c7b8cd470d";
    private static final String INDEPENDENT_RULE_MATERIAL_BASELINE_MANIFEST_SHA256 = "29372bf1a8d2b8d1a40660fb860892c42efb67d57176b90ce4a3e60d2c9fbe02";
    private static final Gson JSON = new GsonBuilder().disableHtmlEscaping().serializeNulls().create();
    private static final String[] OWNERS = {"NonOreMacerationRows", "SourceOreOutputRows", "ExternalOreProcessing", "CompatRecipes"};

    @GameTest(template = "test_empty", batch = "centrifuge_whole_table_isolated", timeoutTicks = 1200)
    public static void knownPhasePairsAndUnrelatedBaseline(GameTestHelper h) throws Exception {
        require(GTMaterialRegistry.registrationPhase() == GTMaterialRegistry.RegistrationPhase.READY, "material bootstrap not READY");
        require(MachineRecipeOverlay.applications() > 0, "post-server recipe/tag overlay not observed");
        JsonObject oracle = readOracle();
        Set<String> known = ids(oracle.getAsJsonArray("knownInputIds"));
        Set<String> unresolved = ids(oracle.getAsJsonArray("unknownInputIds"));
        require(Collections.disjoint(known, unresolved), "known and unresolved input domains overlap");
        Map<String, Integer> expectedPairs = new TreeMap<>();
        for (JsonElement value : oracle.getAsJsonArray("pairExpectations")) {
            JsonObject expectation = value.getAsJsonObject();
            add(expectedPairs, canonical(expectation.get("signature")));
        }
        require(expectedPairs.values().stream().allMatch(count -> count == 1), "oracle contains duplicate expected pair signatures");
        require(total(expectedPairs) == oracle.get("expectedPairRows").getAsInt(), "oracle pair count inconsistent");
        Map<String, Integer> expectedNonPurified = counter(oracle.getAsJsonObject("nonPurifiedFullRows"));
        Map<String, Integer> expectedUnresolved = counter(oracle.getAsJsonObject("unresolvedFullRows"));
        require(total(expectedNonPurified) == oracle.getAsJsonObject("baselineCounts").get("nonPurified").getAsInt(), "oracle non-purified baseline count inconsistent");
        require(total(expectedUnresolved) == oracle.getAsJsonObject("baselineCounts").get("unresolvedRows").getAsInt(), "oracle unresolved baseline count inconsistent");
        Map<String, Integer> expectedElectrolyzer = counter(oracle.getAsJsonObject("electrolyzerFullRows"));
        require(total(expectedElectrolyzer) == oracle.getAsJsonObject("baselineCounts").get("electrolyzer").getAsInt(), "oracle Electrolyzer baseline count inconsistent");
        require(canonical(map(MachineRecipeMaps.Centrifuge, "Centrifuge", MachineRecipeMaps.Centrifuge.mRecipeList.size()))
                .equals(canonical(oracle.getAsJsonObject("recipeMapMetadata").get("Centrifuge"))), "Centrifuge full native map metadata differs from validated raw baseline");
        require(canonical(map(MachineRecipeMaps.Electrolyzer, "Electrolyzer", MachineRecipeMaps.Electrolyzer.mRecipeList.size()))
                .equals(canonical(oracle.getAsJsonObject("recipeMapMetadata").get("Electrolyzer"))), "Electrolyzer full native map metadata differs from validated raw baseline");
        JsonObject beforeProfile = profile(h);
        require(beforeProfile.getAsJsonArray("addonIds").size() == 0, "default no-addon profile required; foreign sentinel contract is separate");
        long beforeTick = h.getLevel().getGameTime();
        Observed before = observe(known, unresolved);
        ElectrolyzerObserved electrolyzerBefore = observeElectrolyzer();
        h.runAfterDelay(1, () -> {
            try {
                readOracle(); // reauthenticate the same test-only classpath bytes on the second observation
                JsonObject afterProfile = profile(h);
                Observed after = observe(known, unresolved);
                ElectrolyzerObserved electrolyzerAfter = observeElectrolyzer();
                require(h.getLevel().getGameTime() > beforeTick, "second observation requires a later server tick");
                require(canonical(beforeProfile).equals(canonical(afterProfile)), "runtime profile changed between observations");
                require(before.fingerprint.equals(after.fingerprint), "registered recipes, native raw values or map metadata changed between observations");
                require(before.knownPairs.equals(after.knownPairs) && before.nonPurified.equals(after.nonPurified)
                        && before.unresolved.equals(after.unresolved), "classified counters changed between observations");
                require(electrolyzerBefore.fingerprint.equals(electrolyzerAfter.fingerprint), "Electrolyzer registered rows or native map metadata changed between observations");
                require(electrolyzerBefore.fullRows.equals(electrolyzerAfter.fullRows), "Electrolyzer full raw counter changed between observations");
                boolean pairsPass = expectedPairs.equals(before.knownPairs);
                boolean nonPurifiedPass = expectedNonPurified.equals(before.nonPurified);
                boolean unresolvedPreserved = expectedUnresolved.equals(before.unresolved);
                boolean electrolyzerPass = expectedElectrolyzer.equals(electrolyzerBefore.fullRows);
                boolean passed = pairsPass && nonPurifiedPass && unresolvedPreserved && electrolyzerPass;
                JsonObject result = object("schema", "gt6.centrifuge-resource-oracle-result", "schemaVersion", 4,
                        "status", passed ? "SCOPED_DEFAULT_539_SOURCE_GREEN" : "RED",
                        "fixtureOrigin", "test_only_classpath_gzip", "fixtureRawBaselineCommit", FIXTURE_RAW_BASELINE_COMMIT,
                        "fixtureRawBaselineManifestSha256", FIXTURE_RAW_BASELINE_MANIFEST_SHA256,
                        "independentRuleMaterialBaselineCommit", INDEPENDENT_RULE_MATERIAL_BASELINE_COMMIT,
                        "independentRuleMaterialBaselineManifestSha256", INDEPENDENT_RULE_MATERIAL_BASELINE_MANIFEST_SHA256,
                        "fixtureSha256", FIXTURE_SHA256, "fixtureRawBytes", FIXTURE_RAW_BYTES,
                        "fixtureGzipBytes", FIXTURE_GZIP_BYTES, "fixtureGzipSha256", FIXTURE_GZIP_SHA256,
                        "snapshotTickBefore", beforeTick,
                        "snapshotTickAfter", h.getLevel().getGameTime(), "stableRawSnapshotSha256", before.fingerprint,
                        "fingerprintBefore", before.fingerprint, "fingerprintAfter", after.fingerprint, "profile", beforeProfile,
                        "profileSha256", sha(canonical(beforeProfile).getBytes(StandardCharsets.UTF_8)),
                        "actualRegisteredRows", before.totalRows,
                        "knownMaterials", oracle.get("knownMaterials"), "expectedKnownPairRows", total(expectedPairs),
                        "actualKnownInputRows", total(before.knownPairs), "knownPairCounterExact", pairsPass,
                        "missingExpectedPairMultiplicity", missing(expectedPairs, before.knownPairs),
                        "extraOrDuplicateKnownPairMultiplicity", missing(before.knownPairs, expectedPairs),
                        "missingPairSamples", missingPairSamples(oracle, before.knownPairs),
                        "nonPurifiedExpectedRows", total(expectedNonPurified), "nonPurifiedActualRows", total(before.nonPurified),
                        "nonPurifiedRawCounterExact", nonPurifiedPass,
                        "nonPurifiedMissingRawMultiplicity", missing(expectedNonPurified, before.nonPurified),
                        "nonPurifiedExtraRawMultiplicity", missing(before.nonPurified, expectedNonPurified),
                        "unresolvedMaterialCount", oracle.getAsJsonArray("unresolvedMaterials").size(),
                        "unresolvedExpectedRows", total(expectedUnresolved), "unresolvedActualRows", total(before.unresolved),
                        "unresolvedRawCounterExact", unresolvedPreserved,
                        "unresolvedMissingRawMultiplicity", missing(expectedUnresolved, before.unresolved),
                        "unresolvedExtraRawMultiplicity", missing(before.unresolved, expectedUnresolved),
                        "electrolyzerExpectedRows", total(expectedElectrolyzer), "electrolyzerActualRows", electrolyzerBefore.totalRows,
                        "electrolyzerFullRawCounterExact", electrolyzerPass,
                        "electrolyzerMissingRawMultiplicity", missing(expectedElectrolyzer, electrolyzerBefore.fullRows),
                        "electrolyzerExtraRawMultiplicity", missing(electrolyzerBefore.fullRows, expectedElectrolyzer),
                        "electrolyzerFingerprintBefore", electrolyzerBefore.fingerprint, "electrolyzerFingerprintAfter", electrolyzerAfter.fingerprint,
                        "unresolvedCoverage", "NONE_IN_OBSERVED_DEFAULT_539_SCOPE; external_phase_overrides_defer; not_original_runtime_parity",
                        "ownershipContract", oracle.get("ownershipContract"), "foreignEqualShapeContract", oracle.get("foreignEqualShapeContract"),
                        "dynamicProvidersInvoked", false, "recipeRegistrationOrReloadInvoked", false);
                System.out.println("GT6_CENTRIFUGE_RESOURCE_ORACLE_RESULT " + canonical(result));
                h.assertTrue(passed, "GT6_CENTRIFUGE_EXPECTED_TABLE_MISMATCH");
                h.succeed();
            } catch (Exception failure) {
                if (failure instanceof RuntimeException runtime) throw runtime;
                throw new IllegalStateException("Centrifuge regression evidence failure", failure);
            }
        });
    }

    private static JsonObject readOracle() throws Exception {
        byte[] bytes = CentrifugePairOracleResource.load(Profile.FORGE_1_20_1, null).json();
        require(bytes.length == FIXTURE_RAW_BYTES, "independent oracle byte size changed");
        require(sha(bytes).equals(FIXTURE_SHA256), "independent oracle bytes changed");
        JsonObject oracle = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
        require(oracle.get("schema").getAsString().equals("gt6.centrifuge-pair-oracle") && oracle.get("schemaVersion").getAsInt() == 4, "wrong oracle schema");
        require(oracle.get("fixtureRawBaselineCommit").getAsString().equals(FIXTURE_RAW_BASELINE_COMMIT), "validated raw baseline identity changed");
        require(oracle.get("fixtureRawBaselineManifestSha256").getAsString().equals(FIXTURE_RAW_BASELINE_MANIFEST_SHA256), "validated raw baseline manifest changed");
        require(oracle.get("independentRuleMaterialBaselineCommit").getAsString().equals(INDEPENDENT_RULE_MATERIAL_BASELINE_COMMIT), "independent rule/material baseline identity changed");
        require(oracle.get("independentRuleMaterialBaselineManifestSha256").getAsString().equals(INDEPENDENT_RULE_MATERIAL_BASELINE_MANIFEST_SHA256), "independent rule/material baseline manifest changed");
        require(oracle.get("knownMaterials").getAsInt() == 539 && oracle.get("expectedPairRows").getAsInt() == 1078, "independent known-pair scope changed");
        require(oracle.getAsJsonObject("baselineCounts").get("nonPurified").getAsInt() == 298
                && oracle.getAsJsonObject("baselineCounts").get("unresolvedRows").getAsInt() == 0
                && oracle.getAsJsonObject("baselineCounts").get("electrolyzer").getAsInt() == 168, "validated raw baseline count scope changed");
        require(oracle.getAsJsonArray("unknownInputIds").isEmpty()
                && oracle.getAsJsonArray("unresolvedMaterials").isEmpty()
                && oracle.getAsJsonObject("unresolvedFullRows").size() == 0, "default539 oracle must not silently retain unresolved inputs/rows");
        return oracle;
    }

    private record ElectrolyzerObserved(Map<String, Integer> fullRows, int totalRows, String fingerprint) {}

    private static ElectrolyzerObserved observeElectrolyzer() throws Exception {
        RecipeMap table = MachineRecipeMaps.Electrolyzer; // never access tables during test class initialization
        require(RecipeMap.RECIPE_MAPS.get(table.mNameInternal) == table, "Electrolyzer map identity is not registered");
        List<Recipe> rows = new ArrayList<>(table.mRecipeList);
        require(!rows.isEmpty(), "actual registered Electrolyzer table is empty");
        List<Set<Recipe>> owners = List.of(NonOreMacerationRows.owned(), SourceOreOutputRows.owned(),
                ExternalOreProcessing.owned(), gregtech.compat.CompatRecipes.owned());
        Map<String, Integer> fullRows = new TreeMap<>();
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        digest.update((canonical(map(table, "Electrolyzer", rows.size())) + "\n").getBytes(StandardCharsets.UTF_8));
        for (int ordinal = 0; ordinal < rows.size(); ordinal++) {
            Recipe row = rows.get(ordinal);
            require(row != null && row.getClass() == Recipe.class, "null/subclass recipe requires an explicit raw serializer");
            JsonObject raw = recipe(row);
            JsonArray rowOwners = new JsonArray();
            for (int index = 0; index < OWNERS.length; index++) if (owners.get(index).contains(row)) rowOwners.add(OWNERS[index]);
            // Exactly the verified probe envelope with ONLY observed ordinal omitted.
            JsonObject full = object("map", table.mNameInternal, "recipe", raw,
                    "recipeRawSha256", sha(canonical(raw).getBytes(StandardCharsets.UTF_8)),
                    "recipeCanonicalSha256", sha(canonical(withoutSnbt(raw)).getBytes(StandardCharsets.UTF_8)),
                    "exactOwners", rowOwners, "sourceAttribution", rowOwners.isEmpty() ? "UNKNOWN" : "exact_identity_owner_ledger");
            String encoded = canonical(full);
            String fullHash = sha(encoded.getBytes(StandardCharsets.UTF_8));
            digest.update((ordinal + ":" + encoded + "\n").getBytes(StandardCharsets.UTF_8));
            add(fullRows, fullHash); // complete full-envelope multiset; duplicates retained
        }
        require(table.mRecipeList.size() == rows.size(), "Electrolyzer table changed during observation");
        return new ElectrolyzerObserved(fullRows, rows.size(), HexFormat.of().formatHex(digest.digest()));
    }


    private record Observed(Map<String, Integer> knownPairs, Map<String, Integer> nonPurified,
            Map<String, Integer> unresolved, int totalRows, String fingerprint) {}

    private static Observed observe(Set<String> known, Set<String> unresolved) throws Exception {
        RecipeMap table = MachineRecipeMaps.Centrifuge; // never access tables during test class initialization
        require(RecipeMap.RECIPE_MAPS.get(table.mNameInternal) == table, "Centrifuge map identity is not registered");
        List<Recipe> rows = new ArrayList<>(table.mRecipeList);
        require(!rows.isEmpty(), "actual registered Centrifuge table is empty");
        List<Set<Recipe>> owners = List.of(NonOreMacerationRows.owned(), SourceOreOutputRows.owned(),
                ExternalOreProcessing.owned(), gregtech.compat.CompatRecipes.owned());
        Map<String, Integer> knownPairs = new TreeMap<>(), nonPurified = new TreeMap<>(), unresolvedRows = new TreeMap<>();
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        digest.update((canonical(map(table, "Centrifuge", rows.size())) + "\n").getBytes(StandardCharsets.UTF_8));
        for (int ordinal = 0; ordinal < rows.size(); ordinal++) {
            Recipe row = rows.get(ordinal);
            require(row != null && row.getClass() == Recipe.class, "null/subclass recipe requires an explicit raw serializer");
            JsonObject raw = recipe(row);
            JsonArray rowOwners = new JsonArray();
            for (int index = 0; index < OWNERS.length; index++) if (owners.get(index).contains(row)) rowOwners.add(OWNERS[index]);
            // Exactly the verified probe envelope with ONLY observed ordinal omitted.
            JsonObject full = object("map", table.mNameInternal, "recipe", raw,
                    "recipeRawSha256", sha(canonical(raw).getBytes(StandardCharsets.UTF_8)),
                    "recipeCanonicalSha256", sha(canonical(withoutSnbt(raw)).getBytes(StandardCharsets.UTF_8)),
                    "exactOwners", rowOwners, "sourceAttribution", rowOwners.isEmpty() ? "UNKNOWN" : "exact_identity_owner_ledger");
            String encoded = canonical(full);
            String fullHash = sha(encoded.getBytes(StandardCharsets.UTF_8));
            digest.update((ordinal + ":" + encoded + "\n").getBytes(StandardCharsets.UTF_8));
            String input = singleInputId(raw);
            if (known.contains(input)) add(knownPairs, canonical(pairProjection(raw)));
            else if (unresolved.contains(input)) add(unresolvedRows, fullHash);
            else add(nonPurified, fullHash);
        }
        require(table.mRecipeList.size() == rows.size(), "Centrifuge table changed during observation");
        return new Observed(knownPairs, nonPurified, unresolvedRows, rows.size(), HexFormat.of().formatHex(digest.digest()));
    }

    private static String singleInputId(JsonObject raw) {
        JsonArray inputs = raw.getAsJsonArray("mInputs");
        if (inputs.size() != 1) return null;
        JsonElement stack = inputs.get(0).getAsJsonObject().get("stack");
        return stack.isJsonNull() ? null : stack.getAsJsonObject().get("registryId").getAsString();
    }

    /** Mirrors build_oracle.py actual_signature; only output empties are compacted. */
    private static JsonObject pairProjection(JsonObject raw) {
        JsonArray outputs = new JsonArray();
        JsonArray nativeOutputs = raw.getAsJsonArray("mOutputs");
        JsonArray chances = raw.getAsJsonArray("effectiveOutputChances"), maxChances = raw.getAsJsonArray("mMaxChances");
        for (int index = 0; index < nativeOutputs.size(); index++) {
            JsonElement value = nativeOutputs.get(index).getAsJsonObject().get("stack");
            if (value.isJsonNull() || value.getAsJsonObject().get("empty").getAsBoolean()) continue;
            outputs.add(object("stack", projectItem(value), "chance", chances.get(index),
                    "maxChance", index < maxChances.size() ? maxChances.get(index) : JsonNull.INSTANCE));
        }
        return object("inputs", projectSlots(raw.getAsJsonArray("mInputs"), false), "outputs", outputs,
                "fluidInputs", projectSlots(raw.getAsJsonArray("mFluidInputs"), true),
                "fluidOutputs", projectSlots(raw.getAsJsonArray("mFluidOutputs"), true),
                "duration", raw.get("mDuration"), "nativeRecipePower", raw.get("mEUt"), "specialValue", raw.get("mSpecialValue"),
                "specialItems", raw.get("mSpecialItems"), "flags", raw.get("flags"),
                "explicitCatalysts", raw.get("explicitCatalystInputs"), "explicitFluidCatalysts", raw.get("explicitCatalystFluidInputs"),
                "explicitFluidPresence", raw.get("explicitPresenceFluidInputs"));
    }

    private static JsonArray projectSlots(JsonArray raw, boolean fluid) {
        JsonArray projected = new JsonArray();
        for (JsonElement slot : raw) {
            JsonElement stack = slot.getAsJsonObject().get("stack");
            projected.add(fluid ? projectFluid(stack) : projectItem(stack));
        }
        return projected;
    }
    private static JsonElement projectItem(JsonElement value) {
        if (value.isJsonNull()) return JsonNull.INSTANCE;
        JsonObject stack = value.getAsJsonObject();
        return object("registryId", stack.get("registryId"), "count", stack.get("count"), "tag", stack.get("tag"));
    }
    private static JsonElement projectFluid(JsonElement value) {
        if (value.isJsonNull()) return JsonNull.INSTANCE;
        JsonObject stack = value.getAsJsonObject();
        return object("registryId", stack.get("registryId"), "amount", stack.get("amount"), "tag", stack.get("tag"));
    }

    private static Set<String> ids(JsonArray values) {
        Set<String> ids = new HashSet<>();
        for (JsonElement value : values) require(ids.add(value.getAsString()), "duplicate input ID in frozen oracle");
        return ids;
    }
    private static Map<String, Integer> counter(JsonObject value) {
        Map<String, Integer> counter = new TreeMap<>();
        for (var entry : value.entrySet()) {
            require(entry.getKey().matches("[0-9a-f]{64}") && entry.getValue().getAsInt() > 0, "invalid full-row baseline multiplicity");
            counter.put(entry.getKey(), entry.getValue().getAsInt());
        }
        return counter;
    }
    private static void add(Map<String, Integer> counter, String key) { counter.merge(key, 1, Math::addExact); }
    private static int total(Map<String, Integer> counter) { return counter.values().stream().mapToInt(Integer::intValue).sum(); }
    private static int missing(Map<String, Integer> expected, Map<String, Integer> actual) {
        int missing = 0;
        for (var entry : expected.entrySet()) missing += Math.max(0, entry.getValue() - actual.getOrDefault(entry.getKey(), 0));
        return missing;
    }
    private static JsonArray missingPairSamples(JsonObject oracle, Map<String, Integer> actual) {
        JsonArray samples = new JsonArray();
        for (JsonElement value : oracle.getAsJsonArray("pairExpectations")) {
            JsonObject expected = value.getAsJsonObject();
            if (!actual.containsKey(canonical(expected.get("signature"))))
                samples.add(object("material", expected.get("material"), "variant", expected.get("variant")));
            if (samples.size() == 8) break;
        }
        return samples;
    }

    // The following 19 raw codec/helper methods are copied byte-for-byte from the verified probe.
    private static JsonObject map(RecipeMap m, String field, int rows) {
        return object("map", m.mNameInternal, "sourceField", "gregtech.content.data.MachineRecipeMaps." + field,
                "class", m.getClass().getName(), "collectionClass", m.mRecipeList.getClass().getName(),
                "mapRegistrationOrdinal", RecipeMap.RECIPE_MAP_LIST.indexOf(m), "registeredRows", rows,
                "rowOrderSemantics", "observed_mRecipeList_iteration_order_not_asserted_registration_order",
                "capacity", object("mInputItemsCount", m.mInputItemsCount, "mOutputItemsCount", m.mOutputItemsCount,
                        "mInputFluidCount", m.mInputFluidCount, "mOutputFluidCount", m.mOutputFluidCount,
                        "mMinimalInputItems", m.mMinimalInputItems, "mMinimalInputFluids", m.mMinimalInputFluids, "mMinimalInputs", m.mMinimalInputs),
                "mNameLocal", m.mNameLocal, "mGUIPath", m.mGUIPath, "mPower", m.mPower,
                "mNeedsOutputs", m.mNeedsOutputs, "mCombinePower", m.mCombinePower,
                "mUseBucketSizeIn", m.mUseBucketSizeIn, "mUseBucketSizeOut", m.mUseBucketSizeOut,
                "mViewerAllowed", m.mViewerAllowed, "mShowVoltageAmperage", m.mShowVoltageAmperage,
                "mInstantRecipes", m.mInstantRecipes, "mLogErrors", m.mLogErrors,
                "mSpecialValuePre", m.mSpecialValuePre, "mSpecialValueMultiplier", m.mSpecialValueMultiplier,
                "mSpecialValuePost", m.mSpecialValuePost, "mMaxFluidInputSize", m.mMaxFluidInputSize,
                "mMaxFluidOutputSize", m.mMaxFluidOutputSize, "mMinInputTankSizes", JSON.toJsonTree(new TreeMap<>(m.mMinInputTankSizes)),
                "hasDynamicOrContextProviders", m.hasDynamicRecipes(), "providersInvoked", false,
                "powerSemantics", "native_recipe_power; not globally EU/t", "unknownWorldPredicates", "not_enumerated");
    }
    private static JsonObject recipe(Recipe r) throws Exception {
        JsonArray effectiveChances = new JsonArray(), itemCatalysts = new JsonArray();
        for (int i = 0; i < r.mOutputs.length; i++) effectiveChances.add(r.getOutputChance(i));
        for (int i = 0; i < r.mInputs.length; i++) {
            // Do not dereference null. Recipe.isCatalystInput otherwise reads only recorded/tool metadata.
            if (r.mInputs[i] == null) itemCatalysts.add(JsonNull.INSTANCE); else itemCatalysts.add(r.isCatalystInput(i));
        }
        return object("class", r.getClass().getName(), "mInputs", items(r.mInputs), "mOutputs", items(r.mOutputs),
                "mFluidInputs", fluids(r.mFluidInputs), "mFluidOutputs", fluids(r.mFluidOutputs),
                "mChances", JSON.toJsonTree(r.mChances), "mMaxChances", JSON.toJsonTree(r.mMaxChances),
                "effectiveOutputChances", effectiveChances,
                "chanceSemantics", "current_raw_arrays; getOutputChance_missing=10000; independent_per_item_per_parallel_process; denominator=10000; fluids_unconditional; mMaxChances_recorded_not_used_by_rollOutputCount",
                "mDuration", r.mDuration, "durationUnit", "native_ticks", "mEUt", r.mEUt,
                "powerSemantics", "native_recipe_power; not globally EU/t", "mSpecialValue", r.mSpecialValue,
                "mSpecialItems", special(r.mSpecialItems, 0),
                "flags", object("mEnabled", r.mEnabled, "mHidden", r.mHidden, "mFakeRecipe", r.mFakeRecipe,
                        "mCanBeBuffered", r.mCanBeBuffered, "mNeedsEmptyOutput", r.mNeedsEmptyOutput,
                        "mMaterialRecovery", r.mMaterialRecovery, "mRequiresEmptyContainerInputs", r.mRequiresEmptyContainerInputs,
                        "mExactItemInputs", r.mExactItemInputs, "mExplicitCatalystsOnly", r.mExplicitCatalystsOnly),
                "explicitCatalystInputs", JSON.toJsonTree(r.explicitCatalystInputs()),
                "effectiveCatalystInputs", itemCatalysts, "explicitCatalystFluidInputs", JSON.toJsonTree(r.explicitCatalystFluidInputs()),
                "explicitPresenceFluidInputs", JSON.toJsonTree(r.explicitPresenceFluidInputs()),
                "viewerInputAlternatives", "not_observed_viewer_only_not_machine_matching");
    }
    private static JsonArray items(ItemStack[] values) throws Exception {
        JsonArray result = new JsonArray();
        for (int i = 0; i < values.length; i++) result.add(object("slot", i, "stack", item(values[i])));
        return result;
    }
    private static JsonArray fluids(FluidStack[] values) throws Exception {
        JsonArray result = new JsonArray();
        for (int i = 0; i < values.length; i++) result.add(object("slot", i, "stack", fluid(values[i])));
        return result;
    }
    private static JsonElement item(ItemStack s) throws Exception {
        if (s == null) return JsonNull.INSTANCE;
        var id = BuiltInRegistries.ITEM.getKey(s.getItem());
        require(id != null, "unregistered item");
        CompoundTag saved = s.save(new CompoundTag());
        JsonArray tags = new JsonArray();
        s.getTags().map(t -> t.location().toString()).sorted().forEach(tags::add);
        JsonObject result = object("empty", s.isEmpty(), "registryId", id.toString(), "count", s.getCount(),
                "itemClass", s.getItem().getClass().getName(), "tag", nbt(s.getTag()),
                "nativeSerializedNbt", nbt(saved), "nativeSerializedSnbt", saved.toString(), "registryTags", tags,
                "serializationSemantics", "Forge_1.20.1_ItemStack.save; count_separate_int_preserves_native_accessor_count; no_1.21_components");
        result.add("explicitComposition", composition(ItemMaterialRegistry.explicit(s.getItem()).orElse(null)));
        result.add("effectiveBaseComposition", composition(ItemMaterialRegistry.base(s.getItem()).orElse(null)));
        if (s.getItem() instanceof MaterialFormItem form)
            result.add("directMaterialForm", object("prefix", form.getPrefix().getName(), "material", materialId(form.getMaterial())));
        else result.add("directMaterialForm", JsonNull.INSTANCE);
        return result;
    }
    private static JsonElement fluid(FluidStack s) throws Exception {
        if (s == null) return JsonNull.INSTANCE;
        var id = BuiltInRegistries.FLUID.getKey(s.getFluid());
        require(id != null, "unregistered fluid");
        CompoundTag saved = s.writeToNBT(new CompoundTag());
        JsonArray tags = new JsonArray();
        BuiltInRegistries.FLUID.wrapAsHolder(s.getFluid()).tags().map(t -> t.location().toString()).sorted().forEach(tags::add);
        return object("empty", s.isEmpty(), "registryId", id.toString(), "amount", s.getAmount(), "amountUnit", "mB",
                "fluidClass", s.getFluid().getClass().getName(), "tag", nbt(s.getTag()),
                "nativeSerializedNbt", nbt(saved), "nativeSerializedSnbt", saved.toString(), "registryTags", tags);
    }
    private static JsonElement nbt(Tag tag) {
        if (tag == null) return JsonNull.INSTANCE;
        JsonElement value;
        if (tag instanceof CompoundTag compound) {
            JsonObject o = new JsonObject();
            for (String key : new TreeSet<>(compound.getAllKeys())) o.add(key, nbt(compound.get(key)));
            value = o;
        } else if (tag instanceof CollectionTag<?> list) {
            JsonArray a = new JsonArray(); for (int i = 0; i < list.size(); i++) a.add(nbt(list.get(i))); value = a;
        } else if (tag instanceof StringTag) value = new JsonPrimitive(tag.getAsString());
        else value = new JsonPrimitive(tag.toString()); // typed native numeric spelling, no precision truncation
        JsonObject result = object("typeId", tag.getId(), "value", value);
        if (tag instanceof ListTag list) result.addProperty("elementTypeId", list.getElementType());
        return result;
    }
    private static JsonElement special(Object value, int depth) throws Exception {
        require(depth < 32, "cyclic/excessively deep mSpecialItems");
        if (value == null) return JsonNull.INSTANCE;
        if (value instanceof ItemStack s) return object("kind", "item", "value", item(s));
        if (value instanceof FluidStack s) return object("kind", "fluid", "value", fluid(s));
        if (value instanceof Tag t) return object("kind", "nbt", "value", nbt(t));
        if (value instanceof String || value instanceof Boolean || value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long)
            return object("kind", value.getClass().getName(), "value", JSON.toJsonTree(value));
        JsonArray a = new JsonArray();
        if (value instanceof Object[] values) for (Object entry : values) a.add(special(entry, depth + 1));
        else if (value instanceof List<?> values) for (Object entry : values) a.add(special(entry, depth + 1));
        else throw new IllegalStateException("Unsupported mSpecialItems class: " + value.getClass().getName());
        return object("kind", value.getClass().getName(), "values", a);
    }
    private static JsonElement composition(ItemComposition c) {
        if (c == null) return JsonNull.INSTANCE;
        return object("prefix", c.prefix() == null ? null : c.prefix().getName(), "components", components(c.components()),
                "source", c.source(), "recoverable", c.recoverable(), "semantics", "per_item_base_not_damage_scaled");
    }
    private static JsonObject materialId(GTMaterial m) {
        return object("id", m.getId(), "name", m.getName(), "resolvedId", m.resolve().getId(), "resolvedName", m.resolve().getName());
    }
    private static JsonArray components(List<MaterialComponent> components) {
        JsonArray a = new JsonArray();
        for (MaterialComponent c : components) a.add(object("material", materialId(c.material()), "amountU", c.amount()));
        return a;
    }
    private static Iterable<JsonObject> materials() {
        // Full definition domain of the selected common generators, including aliases and absent recipe candidates.
        return () -> GTMaterialRegistry.allMaterials().stream().map(m -> {
            JsonArray props = new JsonArray(), aliases = new JsonArray(), reregistrations = new JsonArray(), byproducts = new JsonArray();
            m.getProperties().stream().map(Enum::name).sorted().forEach(props::add);
            m.getAliasesToThis().stream().sorted(Comparator.comparing(GTMaterial::getName)).forEach(v -> aliases.add(materialId(v)));
            m.getReRegistrations().stream().sorted(Comparator.comparing(GTMaterial::getName)).forEach(v -> reregistrations.add(materialId(v)));
            m.getByProducts().forEach(v -> byproducts.add(materialId(v)));
            return object("material", materialId(m), "valid", m.isValid(), "sourceMod", m.getSourceModName(),
                    "compositionDivider", m.getCompositionDivider(), "components", components(m.getCompositionComponents()),
                    "properties", props, "meltingPointK", m.getMeltingPoint(), "targetPulver", materialId(m.getTargetPulverMaterial()),
                    "targetPulverAmountU", m.getTargetPulverAmount(), "targetCrushing", materialId(m.getTargetCrushingMaterial()),
                    "targetCrushingAmountU", m.getTargetCrushingAmount(), "oreMultiplier", m.getOreMultiplier(),
                    "oreProcessingMultiplier", m.getOreProcessingMultiplier(), "byproducts", byproducts,
                    "aliasesToThis", aliases, "reRegistrations", reregistrations, "unitU", GTValues.U);
        }).iterator();
    }
    private static Iterable<JsonObject> bindings() {
        // Catalog-backed bindings only; each actual field retained, no winning-form resolver invocation.
        return () -> new TreeMap<>(RegisteredFluids.all()).entrySet().stream().map(field -> {
            var e = field.getValue();
            var still = GTFluids.still(field.getKey()); var flowing = GTFluids.flowing(field.getKey());
            Fluid nativeStill = e.isVanillaWater() ? Fluids.WATER : e.isVanillaLava() ? Fluids.LAVA
                    : still != null && still.isPresent() ? still.get() : null;
            String phase = e.textureMode().name().equals("GENERIC_MOLTEN") ? "molten" : e.gas() ? "gas" : "liquid_or_other";
            return object("field", field.getKey(), "canonicalField", RegisteredFluids.canonicalField(field.getKey()),
                    "materialKey", e.materialKey(), "boundMaterial", RegisteredFluids.boundMaterial(e.registryName()),
                    "registryName", e.registryName(), "textureMode", e.textureMode().name(), "gas", e.gas(), "flags", e.flags(),
                    "nativeStillId", nativeStill == null ? null : BuiltInRegistries.FLUID.getKey(nativeStill).toString(),
                    "nativeFlowingId", flowing != null && flowing.isPresent() ? BuiltInRegistries.FLUID.getKey(flowing.get()).toString() : null,
                    "phaseMetadata", phase, "scaleMbPerUByCurrentResolverConvention", phase.equals("molten") ? 144 : 1000,
                    "scaleSemantics", "metadata_convention_not_executed_materialFluid_resolution",
                    "temperatureK", e.temperature(), "bindingAvailability", nativeStill == null ? "unbound" : "bound");
        }).iterator();
    }
    private static JsonObject profile(GameTestHelper h) {
        JsonArray mods = new JsonArray(), packs = new JsonArray(), addons = new JsonArray();
        ModList.get().getMods().stream().sorted(Comparator.comparing(m -> m.getModId())).forEach(m -> mods.add(object("id", m.getModId(), "version", m.getVersion().toString())));
        h.getLevel().getServer().getPackRepository().getSelectedIds().forEach(packs::add);
        gregtech.api.addon.GregTechAddons.registeredIds().forEach(addons::add);
        var overlay = MachineRecipeOverlay.lastResult();
        JsonObject worldgen = new JsonObject();
        // Explicit common-settings allowlist; never dump environment, config files, or client settings.
        for (var setting : new gregtech.GregTechConfig.Worldgen[] {
                gregtech.GregTechConfig.Worldgen.NEXUS, gregtech.GregTechConfig.Worldgen.GEOLOGY,
                gregtech.GregTechConfig.Worldgen.BEDROCK_ORES, gregtech.GregTechConfig.Worldgen.DEPOSITS,
                gregtech.GregTechConfig.Worldgen.WATER_BODIES, gregtech.GregTechConfig.Worldgen.FLUID_SPRINGS,
                gregtech.GregTechConfig.Worldgen.VEGETATION, gregtech.GregTechConfig.Worldgen.HIVES,
                gregtech.GregTechConfig.Worldgen.SURFACE_ROCKS, gregtech.GregTechConfig.Worldgen.DUNGEONS })
            worldgen.addProperty(setting.name(), setting.enabled());
        return object("mods", mods, "selectedPacks", packs, "addonIds", addons,
                "configScope", "explicit_GregTech_common_settings_only; client_and_external_mod_configs_not_observed",
                "config", object("explodeByOverload", gregtech.GregTechConfig.explodeByOverload(),
                        "breakByOverload", gregtech.GregTechConfig.breakByOverload(), "worldgen", worldgen),
                "materialPhase", GTMaterialRegistry.registrationPhase().name(), "overlayApplications", MachineRecipeOverlay.applications(),
                "overlayResult", object("removed", overlay.removed(), "added", overlay.added(), "rejected", overlay.rejected(), "baselineRows", overlay.baselineRows(), "skipped", overlay.skipped()),
                "lifecycle", "GameTest_server_after_commonSetup_recipesReady_and_recipe_tag_overlay; two_consecutive_ticks_observed",
                "profileLimitations", "selected_pack_ids_and_mod_id_versions_are_not_pack_content_hashes; external_config_and_dynamic_predicates_unknown");
    }
    private static JsonElement withoutSnbt(JsonElement value) {
        if (value.isJsonArray()) { JsonArray out = new JsonArray(); for (JsonElement v : value.getAsJsonArray()) out.add(withoutSnbt(v)); return out; }
        if (value.isJsonObject()) { JsonObject out = new JsonObject(); for (var e : value.getAsJsonObject().entrySet())
            if (!e.getKey().equals("nativeSerializedSnbt")) out.add(e.getKey(), withoutSnbt(e.getValue())); return out; }
        return value;
    }
    private static JsonObject object(Object... entries) {
        JsonObject out = new JsonObject();
        for (int i = 0; i < entries.length; i += 2) out.add((String) entries[i], entries[i + 1] instanceof JsonElement j ? j : JSON.toJsonTree(entries[i + 1]));
        return out;
    }
    private static String canonical(JsonElement value) {
        if (value.isJsonObject()) { List<String> parts = new ArrayList<>();
            TreeMap<String, JsonElement> sorted = new TreeMap<>();
            value.getAsJsonObject().entrySet().forEach(e -> sorted.put(e.getKey(), e.getValue()));
            sorted.forEach((key, v) -> parts.add(JSON.toJson(key) + ":" + canonical(v)));
            return "{" + String.join(",", parts) + "}"; }
        if (value.isJsonArray()) { List<String> parts = new ArrayList<>(); value.getAsJsonArray().forEach(v -> parts.add(canonical(v))); return "[" + String.join(",", parts) + "]"; }
        return JSON.toJson(value);
    }
    private static String sha(byte[] value) throws Exception { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value)); }
    private static void require(boolean condition, String message) { if (!condition) throw new IllegalStateException(message); }
}
