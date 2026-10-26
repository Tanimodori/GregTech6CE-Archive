package gregtech.gametest;
import com.google.gson.JsonObject;
import gregtech.content.recipe.SharedPurifiedCentrifugeRows;
import gregtech.content.data.MachineRecipeMaps;
import gregtech.internal.recipe.Recipe;
import gregtech.internal.recipe.RecipeMap;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.event.server.ServerStoppedEvent;
import java.nio.file.*;
import java.util.*;

/** Production-only Forge1.20.1 real event observer. READ-ONLY on recipes: never calls clear/rebuild,
 * posts an event, stops a server or deletes a recipe. External checker must require this receipt.
 */
@Mod.EventBusSubscriber(modid="gt6ce")
public final class SharedPurifiedCentrifugeStopObserver {
 private SharedPurifiedCentrifugeStopObserver(){}
 private static final String NS="gregtech_centrifuge_lifecycle_audit";
 private static Armed armed;private static boolean consumed;
 private record Armed(MinecraftServer server,Path world,String nonce,Set<Recipe> active,
                      RecipeMap foreignMap,Recipe foreignSentinel){}
 public static synchronized void armFromStartupAddon(GameTestHelper h)throws Exception{
  require(NS.equals(System.getProperty("forge.enabledGameTestNamespaces","")),"exact isolated namespace");
  require(armed==null&&!consumed,"one arm per JVM");
  String nonce=System.getenv("GT6_CENTRIFUGE_STOP_NONCE");require(nonce!=null&&nonce.matches("[0-9a-f]{32}"),"runner supplied32hex nonce");
  var server=h.getLevel().getServer();Path run=Path.of(System.getenv("GT6_CENTRIFUGE_LIFECYCLE_DIRECTORY")).toRealPath();
  Path world=server.getWorldPath(LevelResource.ROOT).toRealPath();
  require(world.startsWith(run)&&!world.equals(run)&&Files.exists(world.resolve(".centrifuge-lifecycle-used")),"fresh owned world marker");
  require(!Files.exists(world.resolve(".centrifuge-stop-event.json")),"refuse receipt overwrite");
  require(server.getPlayerList().getPlayerCount()==0,"no players");
  Set<Recipe> active=SharedPurifiedCentrifugeRows.owned();
  require(!active.isEmpty()&&MachineRecipeMaps.Centrifuge.mRecipeList.containsAll(active),"actual live owned rows at arm");
  // Existing explicit startup-addon contract, not inferred from arbitrary recipe-table shape.
  RecipeMap foreign=RecipeMap.RECIPE_MAPS.get("addon_sample.recipe.press");require(foreign!=null,"startup addon fixture map required for real-stop contract");
  Recipe sentinel=foreign.findRecipe(List.of(new ItemStack(Items.IRON_INGOT)),List.of(),false,foreign.mInputItemsCount,foreign.mOutputItemsCount);
  require(sentinel!=null&&sentinel.mOutputs.length==1&&sentinel.mOutputs[0].is(Items.IRON_NUGGET),"known independent startup addon sentinel");
  require(!active.contains(sentinel),"foreign sentinel not claimed by source ledger");
  armed=new Armed(server,world,nonce,active,foreign,sentinel);
  System.out.println("[centrifuge-stop-arm] nonce="+nonce+" owned="+active.size()+" world="+world);
 }
 @SubscribeEvent(priority=EventPriority.LOWEST)
 public static synchronized void stopped(ServerStoppedEvent event){
  if(!NS.equals(System.getProperty("forge.enabledGameTestNamespaces",""))||armed==null)return;
  Armed state=armed;armed=null;consumed=true;JsonObject result=new JsonObject();
  result.addProperty("schema",1);result.addProperty("namespace",NS);result.addProperty("nonce",state.nonce);
  result.addProperty("world",state.world.toString());result.addProperty("event","ServerStoppedEvent");
  result.addProperty("priority","LOWEST");result.addProperty("armedOwnedRows",state.active.size());result.addProperty("passed",false);
  try{
   require(event.getServer()==state.server&&event.getServer().getWorldPath(LevelResource.ROOT).toRealPath().equals(state.world),"same actual server/world");
   result.addProperty("realEventObserved",true);
   require(SharedPurifiedCentrifugeRows.owned().isEmpty(),"owned ledger not cleared by production stop handler");
   require(SharedPurifiedCentrifugeRows.statuses().isEmpty(),"statuses not cleared by production stop handler");
   for(var row:state.active)require(!MachineRecipeMaps.Centrifuge.mRecipeList.contains(row),"armed owned row survived stop");
   result.addProperty("ownedAndStatusesEmpty",true);result.addProperty("armedOwnedRowsAbsent",true);
   require(state.foreignMap.mRecipeList.contains(state.foreignSentinel),"foreign startup object removed by source cleanup");
   Recipe selected=state.foreignMap.findRecipe(List.of(new ItemStack(Items.IRON_INGOT)),List.of(),false,state.foreignMap.mInputItemsCount,state.foreignMap.mOutputItemsCount);
   require(selected==state.foreignSentinel,"foreign startup sentinel identity not selected after stop");
   result.addProperty("foreignSentinelPreserved",true);result.addProperty("passed",true);
  }catch(Throwable error){result.addProperty("error",error.toString());}
  try{
   Path target=state.world.resolve(".centrifuge-stop-event.json"),temporary=state.world.resolve(".centrifuge-stop-event."+state.nonce+".tmp");
   require(!Files.exists(target),"refuse stop receipt overwrite");
   Files.writeString(temporary,result.toString(),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE);
   Files.move(temporary,target,StandardCopyOption.ATOMIC_MOVE);
  }catch(Throwable error){result.addProperty("passed",false);result.addProperty("receiptError",error.toString());}
  System.out.println("[centrifuge-stop-event] "+result);
 }
 private static void require(boolean test,String message){if(!test)throw new IllegalStateException(message);}
}
