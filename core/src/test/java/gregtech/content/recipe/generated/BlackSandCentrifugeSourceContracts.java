package gregtech.content.recipe.generated;
import java.util.*;
/** Exact pinned own BlocksGT.Sands C calls, official314/317/320 and W318/321/324.
 * Direct loader invocation; not a native registration or addon-completeness test. */
public final class BlackSandCentrifugeSourceContracts {
 private static int checks;
 private static void check(boolean ok,String message){checks++;if(!ok)throw new AssertionError(message);}
 public static void main(String[] args){
  String[] ids={"sand_magnetite","sand_basalt_magnetite","sand_granite_magnetite"};
  String[][] outputs={{"i:dust:Deepslate:6","i:dust:RedSand:3","i:dustTiny:V2O5:12","i:dustTiny:Sn:6","i:dustTiny:Zn:3"},
   {"i:dust:Gabbro:6","i:dust:RedSand:3","i:dustTiny:V2O5:12","i:dustTiny:Cu:6","i:dustTiny:Ni:3"},
   {"i:dust:GraniteBlack:6","i:dust:RedSand:3","i:dustTiny:V2O5:12","i:dustTiny:Pb:6","i:dustTiny:Co:3"}};
  int[] seen=new int[3];
  GeneratedRecipeSink.emitSource((opt,map,power,ticks,chance,in,fi,fo,out)->{
   for(int n=0;n<ids.length;n++)if(Arrays.asList(in).contains("tech:"+ids[n]+":1")){
    seen[n]++;check(opt,"source optimize T");check(map.equals("Centrifuge"),"only C");
    check(power==16&&ticks==288,"source power16 / ticks288; input1 blocks optimize");
    check(Arrays.equals(chance,new long[]{7500,5000,2500,2500,2500}),"independent chance per ordered slot");
    check(Arrays.equals(in,new String[]{"tech:"+ids[n]+":1"}),"exact own black-sand identity; not blockDust/dust");
    check(fi.length==0&&fo.length==0,"no fluid");check(Arrays.equals(out,outputs[n]),"five ordered source outputs");
   }
  },GTOresGen::load);
  for(int n:seen)check(n==1,"each exact source call appears once");
  System.out.println("BlackSand source contracts PASS "+checks+" (pure JDK; not native)");
 }
}
