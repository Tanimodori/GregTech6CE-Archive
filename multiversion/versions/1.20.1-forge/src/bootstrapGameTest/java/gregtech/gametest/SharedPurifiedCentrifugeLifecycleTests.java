package gregtech.gametest;

import gregtech.content.recipe.SharedPurifiedCentrifugeRows;
import gregtech.content.data.MachineRecipeMaps;
import gregtech.content.data.MaterialPrefix;
import gregtech.internal.material.MaterialEquivalence;
import gregtech.internal.recipe.Recipe;
import gregtech.internal.recipe.RecipeMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import java.nio.file.*;
import java.util.*;

/** Forge 1.20.1 isolated ownership and real resource-reload regression.
 * Requires the shared purified Centrifuge producer; the full-table oracle runs separately.
 * One case / fresh isolated disposable JVM. No join/get on the Minecraft server thread.
 */
@GameTestHolder("gregtech_centrifuge_lifecycle_audit")
@PrefixGameTestTemplate(false)
public final class SharedPurifiedCentrifugeLifecycleTests {
 private static boolean started;
 @GameTest(template="test_empty",batch="centrifuge_lifecycle_isolated",timeoutTicks=8000)
 public static void foreignCollisionAndTwoActualReloadsKeepOwnedPairs(GameTestHelper h)throws Exception{
  String enabled=System.getProperty("forge.enabledGameTestNamespaces","");
  h.assertTrue("gregtech_centrifuge_lifecycle_audit".equals(enabled),"exact isolated namespace required");
  h.assertTrue(!started,"one cold case per JVM");started=true;
  String configured=System.getenv("GT6_CENTRIFUGE_LIFECYCLE_DIRECTORY");
  h.assertTrue(configured!=null&&!configured.isBlank(),"explicit disposable run directory required");
  Path directory=Path.of(configured).toRealPath(),world=h.getLevel().getServer().getWorldPath(LevelResource.ROOT).toRealPath();
  h.assertTrue(directory.getFileName().toString().startsWith("gt6-centrifuge-lifecycle-"),"dedicated disposable directory prefix");
  h.assertTrue(world.startsWith(directory)&&!world.equals(directory),"actual world inside disposable run directory");
  h.assertTrue(h.getLevel().getServer().getPlayerList().getPlayerCount()==0,"no players in diagnostic world");
  Path marker=world.resolve(".centrifuge-lifecycle-used");
  h.assertTrue(!Files.exists(marker),"fresh world required");Files.writeString(marker,UUID.randomUUID().toString(),StandardOpenOption.CREATE_NEW);
  new Probe(h).start();
 }
 private static final class Probe {
  final GameTestHelper h;final net.minecraft.server.MinecraftServer server;
  final RecipeMap map=MachineRecipeMaps.Centrifuge;final List<String> packs;
  Map<String,Integer> baseline;Map<String,String> baselineStatuses;
  Throwable failure;boolean inFlight,closing,restoring,finished;int verifiedReloads;
  Probe(GameTestHelper h){this.h=h;server=h.getLevel().getServer();packs=List.copyOf(server.getPackRepository().getSelectedIds());}
  void start(){
   try{
    require(!SharedPurifiedCentrifugeRows.owned().isEmpty(),"new source producer owns actual accepted rows");
    baseline=multiset(map.mRecipeList);baselineStatuses=statuses();
    collision();assertOwnedSourceRules();
    h.runAfterDelay(6000,()->{if(!finished){record(new IllegalStateException("soft reload deadline"));closing=true;if(!inFlight)restore();}});
    reload(0);
   }catch(Throwable error){record(error);restore();}
  }
  void collision(){
   Recipe selected=null;
   for(var row:SharedPurifiedCentrifugeRows.owned()){
    if(row.mInputs.length!=1)continue;
    var form=MaterialEquivalence.form(row.mInputs[0]);
    if(form!=null&&form.prefix()==MaterialPrefix.crushedPurified
        &&SharedPurifiedCentrifugeRows.statuses().getOrDefault(form.material().resolve(),"").startsWith("PLANNED")){
     selected=row;break;
    }
   }
   require(selected!=null,"real planned whole row selected by explicit ownership, not inferred shape");
   ItemStack input=selected.mInputs[0].copy();String expectedShape=fingerprint(selected);
   Set<Recipe> foreignBefore=Collections.newSetFromMap(new IdentityHashMap<>());
   foreignBefore.addAll(map.mRecipeList);foreignBefore.removeAll(SharedPurifiedCentrifugeRows.owned());
   Recipe sentinel=null;Throwable caught=null;
   try{
    SharedPurifiedCentrifugeRows.clear();
    require(SharedPurifiedCentrifugeRows.owned().isEmpty()&&SharedPurifiedCentrifugeRows.statuses().isEmpty(),"clear drops only ledger and diagnostics");
    require(map.mRecipeList.containsAll(foreignBefore),"clear preserves exact nonowned instances");
    // Deliberately same shape as the source row. Ownership is this returned object, never the shape.
    Recipe inserted=new Recipe(copy(selected.mInputs),copy(selected.mOutputs),selected.mSpecialItems,
        selected.mChances.clone(),copy(selected.mFluidInputs),copy(selected.mFluidOutputs),selected.mDuration,selected.mEUt,selected.mSpecialValue);
    inserted.mEnabled=selected.mEnabled;System.arraycopy(selected.mMaxChances,0,inserted.mMaxChances,0,selected.mMaxChances.length);
    inserted.mCanBeBuffered=selected.mCanBeBuffered;inserted.mNeedsEmptyOutput=selected.mNeedsEmptyOutput;
    inserted.mMaterialRecovery=selected.mMaterialRecovery;inserted.mRequiresEmptyContainerInputs=selected.mRequiresEmptyContainerInputs;
    inserted.mExactItemInputs=selected.mExactItemInputs;inserted.mExplicitCatalystsOnly=selected.mExplicitCatalystsOnly;
    inserted.withCatalystInputs(selected.explicitCatalystInputs());inserted.withCatalystFluidInputs(selected.explicitCatalystFluidInputs());
    inserted.withPresenceFluidInputs(selected.explicitPresenceFluidInputs());
    sentinel=map.addRecipe(inserted,true,selected.mFakeRecipe,selected.mHidden,true);
    require(sentinel!=null&&fingerprint(sentinel).equals(expectedShape),"foreign equal-shaped same-input sentinel actually accepted");
    for(int round=0;round<2;round++){
     lookup(input);SharedPurifiedCentrifugeRows.rebuild();
     require(map.mRecipeList.contains(sentinel)&&lookup(input)==sentinel,"foreign exact sentinel wins after rebuild and warm lookup");
     require(!SharedPurifiedCentrifugeRows.owned().contains(sentinel),"rejected producer never claims foreign sentinel");
     require(map.mRecipeList.containsAll(foreignBefore),"unrelated nonowned identities retained");
     long sameInput=map.mRecipeList.stream().filter(r->sameInput(r,input)).count();
     require(sameInput==1,"collision does not re-add another source or legacy row");
     require(multiset(map.mRecipeList).equals(baseline),"equal-shaped foreign replacement preserves entire C logical multiset");
    }
   }catch(Throwable error){caught=error;}
   finally{
    if(sentinel!=null)map.unlink(sentinel); // ONLY the exact object this test inserted.
    try{SharedPurifiedCentrifugeRows.rebuild();require(multiset(map.mRecipeList).equals(baseline),"collision finally restored C multiset");}
    catch(Throwable cleanup){if(caught==null)caught=cleanup;else caught.addSuppressed(cleanup);}
   }
   if(caught!=null)throw new IllegalStateException("collision or cleanup failed",caught);
  }
  void reload(int round){
   try{
    inFlight=true;
    server.reloadResources(packs).whenCompleteAsync((ignored,error)->{
     inFlight=false;if(error!=null)record(error);
     if(closing||failure!=null){restore();return;}
     try{
      require(multiset(map.mRecipeList).equals(baseline),"actual resource reload "+round+" preserves C duplicate multiplicity");
      require(statuses().equals(baselineStatuses),"phase unresolved/compatibility statuses stable and visible");
      assertOwnedSourceRules();verifiedReloads++;
      if(round==0)reload(1);else finish();
     }catch(Throwable assertion){record(assertion);restore();}
    },server);
   }catch(Throwable error){inFlight=false;record(error);restore();}
  }
  void assertOwnedSourceRules(){
   require(!SharedPurifiedCentrifugeRows.owned().isEmpty(),"owned source rows still present");
   for(var row:SharedPurifiedCentrifugeRows.owned()){
    require(map.mRecipeList.contains(row),"ledger contains only live accepted identities");
    var form=MaterialEquivalence.form(row.mInputs[0]);require(form!=null,"owned direct input form");
    String status=SharedPurifiedCentrifugeRows.statuses().getOrDefault(form.material().resolve(),"");
    if(!status.startsWith("PLANNED")){require(status.contains("LEGACY_COMPATIBILITY_NOT_ALIGNED"),"unresolved rows explicitly marked, not silently aligned");continue;}
    int scale=form.prefix()==MaterialPrefix.crushedPurified?9:1;
    require(row.mDuration==scale*16L*(form.material().getToolQuality()+1L)&&row.mEUt==16,"shared source work/power, no resurrected120 legacy producer");
    for(int i=0;i<row.mChances.length;i++)require(row.mChances[i]==(i==0?10000:1000),"source slot chance alignment, not5000");
   }
  }
  void restore(){
   closing=true;if(inFlight||restoring||finished)return;restoring=true;inFlight=true;
   try{server.reloadResources(packs).whenCompleteAsync((ignored,error)->{
    inFlight=false;if(error!=null)record(new IllegalStateException("resource restoration failed; discard isolated JVM",error));
    else try{SharedPurifiedCentrifugeRows.rebuild();if(baseline!=null)require(multiset(map.mRecipeList).equals(baseline),"failure cleanup restored C baseline");}catch(Throwable cleanup){record(cleanup);}
    finish();
   },server);}catch(Throwable error){inFlight=false;record(error);finish();}
  }
  void finish(){
   if(finished||inFlight)return;finished=true;
   if(failure!=null){h.fail("Centrifuge lifecycle FAILED after cleanup attempt; discard isolated world if restoration not proven: "+failure);return;}
   require(verifiedReloads==2,"two real server resource reloads completed");
   // Optional real-stop contract is armed ONLY after all ordinary checks pass. XML success is
   // insufficient: an external runner must require the later LOWEST ServerStoppedEvent receipt.
   if(System.getenv("GT6_CENTRIFUGE_STOP_NONCE")!=null)
    try{SharedPurifiedCentrifugeStopObserver.armFromStartupAddon(h);}
    catch(Exception error){h.fail("actual-stop observer failed to arm: "+error);return;}
   h.succeed();
  }
  void record(Throwable error){if(failure==null)failure=error;else failure.addSuppressed(error);}
  Recipe lookup(ItemStack input){return map.findRecipe(List.of(input.copy()),List.of(),false,map.mInputItemsCount,map.mOutputItemsCount);}
 }
 private static boolean sameInput(Recipe r,ItemStack input){return r.mInputs.length==1&&r.mFluidInputs.length==0
     &&ItemStack.isSameItemSameTags(r.mInputs[0],input)&&r.mInputs[0].getCount()==input.getCount();}
 private static void require(boolean test,String message){if(!test)throw new IllegalStateException(message);}
 private static ItemStack[] copy(ItemStack[] a){return Arrays.stream(a).map(s->s==null?ItemStack.EMPTY:s.copy()).toArray(ItemStack[]::new);}
 private static FluidStack[] copy(FluidStack[] a){return Arrays.stream(a).map(s->s==null?FluidStack.EMPTY:s.copy()).toArray(FluidStack[]::new);}
 private static Map<String,String> statuses(){Map<String,String> out=new TreeMap<>();SharedPurifiedCentrifugeRows.statuses().forEach((m,s)->out.put(m.getId()+"/"+m.getName(),s));return out;}
 private static Map<String,Integer> multiset(Collection<Recipe> rows){Map<String,Integer> out=new TreeMap<>();for(var r:rows)out.merge(fingerprint(r),1,Integer::sum);return out;}
 /** Same-JVM deterministic logical projection, NOT the full raw/canonical export codec.
  * The independent whole-table native oracle separately verifies all raw fields and multiplicity.
  */
 private static String fingerprint(Recipe r){
  return r.getClass().getName()+"|"+items(r.mInputs)+"|"+items(r.mOutputs)+"|"+fluids(r.mFluidInputs)+"|"+fluids(r.mFluidOutputs)
      +"|"+Arrays.toString(r.mChances)+"|"+Arrays.toString(r.mMaxChances)+"|"+r.mDuration+"|"+r.mEUt+"|"+r.mSpecialValue
      +"|"+String.valueOf(r.mSpecialItems)+"|"+r.mEnabled+"|"+r.mHidden+"|"+r.mFakeRecipe+"|"+r.mCanBeBuffered+"|"+r.mNeedsEmptyOutput
      +"|"+r.mMaterialRecovery+"|"+r.mRequiresEmptyContainerInputs+"|"+r.mExactItemInputs+"|"+r.mExplicitCatalystsOnly
      +"|"+Arrays.toString(r.explicitCatalystInputs())+"|"+Arrays.toString(r.explicitCatalystFluidInputs())+"|"+Arrays.toString(r.explicitPresenceFluidInputs());
 }
 private static List<String> items(ItemStack[] a){var out=new ArrayList<String>();for(var s:a)out.add(s==null||s.isEmpty()?"EMPTY":BuiltInRegistries.ITEM.getKey(s.getItem())+"/"+s.getCount()+"/"+s.save(new CompoundTag()));return out;}
 private static List<String> fluids(FluidStack[] a){var out=new ArrayList<String>();for(var s:a)out.add(s==null||s.isEmpty()?"EMPTY":BuiltInRegistries.FLUID.getKey(s.getFluid())+"/"+s.getAmount()+"/"+s.writeToNBT(new CompoundTag()));return out;}
}
