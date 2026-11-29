import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.Instruction;
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

class VerifyPatch {
    private static final String EXTENSIONS = "Lapp/spicetify/extension/spotify/extensions/";
    private static final String SETTINGS = "Lapp/spicetify/extension/spotify/settings/InstalledPatches;";
    private static final String LYRICS = "Lcom/spotify/lyrics/fullscreenview/page/LyricsFullscreenPageActivity;";
    private static final String CHIP_RENDERER = "Lp/ug;";
    private static final String NOW_PLAYING = "Lp/lpt;";
    private static final String LYRICS_PANEL = EXTENSIONS + "ContinuousLyrics$Panel;";
    private static final String MENUS = EXTENSIONS + "ExtensionMenus;";
    private static final String MENU_BRIDGE = EXTENSIONS + "nativebridge/MenuBridge;";

    public static void main(String[] args) throws Exception {
        var targets = Set.of(LYRICS, "Lp/wph0;", CHIP_RENDERER, NOW_PLAYING, "Lp/xch0;", "Lp/bx1;", "Lp/q5k0;",
                "Lp/k1f0;", "Lp/j32;", "Lp/i02;", "Lp/ajp;",
                LYRICS_PANEL, SETTINGS, MENUS, MENU_BRIDGE);
        Map<String, ClassDef> classes = new HashMap<>();
        var apk = DexFileFactory.loadDexContainer(new File(args[0]), null);
        for (var dex : apk.getDexEntryNames()) {
            for (var type : apk.getEntry(dex).getDexFile().getClasses()) {
                if (!targets.contains(type.getType())) continue;
                if (classes.put(type.getType(), type) != null) {
                    throw new AssertionError("Duplicate class: " + type.getType());
                }
            }
        }
        if (!classes.keySet().equals(targets)) throw new AssertionError("Missing patch classes");
        requireReference(classes.get(LYRICS), "onCreate", EXTENSIONS + "ContinuousLyrics;->open(Landroid/app/Activity;)V");
        requireReference(classes.get("Lp/wph0;"), "b", EXTENSIONS + "ContinuousLyrics;->redirectPage(Ljava/lang/Object;)V");
        requireReference(classes.get(NOW_PLAYING), "a",
                EXTENSIONS + "PlayerControls;->withPlaylistControl(Landroid/view/ViewGroup;Landroid/view/View;Ljava/util/List;)Ljava/util/List;");
        requireReference(classes.get(NOW_PLAYING), "a", EXTENSIONS + "InlineLyrics;->wrap(Landroid/view/View;)Landroid/view/View;");
        requireReference(classes.get("Lp/xch0;"), "a1", EXTENSIONS + "InlineLyrics;->publish(Ljava/lang/Object;Ljava/lang/Object;)V");
        requireReference(classes.get("Lp/q5k0;"), "s", EXTENSIONS + "SavedInSearch;->captureFolders(Ljava/util/List;)V");
        requireReference(classes.get("Lp/bx1;"), "i", EXTENSIONS
                + "SavedInFolders;->sections(Ljava/lang/String;Ljava/util/List;Ljava/util/List;)[Ljava/util/List;");
        requireReference(classes.get("Lp/k1f0;"), "i",
                EXTENSIONS + "SavedInFolders;->visible(Ljava/util/List;)Ljava/util/List;");
        requireReference(classes.get("Lp/j32;"), "invoke",
                EXTENSIONS + "SavedInFolders;->toggle(Ljava/lang/Object;)Z");
        requireReference(classes.get("Lp/i02;"), "n1",
                EXTENSIONS + "SavedInFolders;->addSortOption(Landroid/view/View;)V");
        requireReference(classes.get("Lp/ajp;"), "l",
                EXTENSIONS + "SavedInFolders;->withRadioSource(Ljava/util/List;Ljava/lang/Object;)Ljava/util/List;");
        requireHiddenVideoChip(classes.get(CHIP_RENDERER));
        requireIconOnlyConnect(classes.get(NOW_PLAYING));
        requireReference(classes.get(LYRICS_PANEL), "<init>", "Landroid/widget/ScrollView;->setVerticalScrollBarEnabled(Z)V");
        requireReference(classes.get(MENUS), "onTrackItem",
                EXTENSIONS + "PlayerControls;->toggleMenuLove(Landroid/content/Context;Ljava/lang/String;)V");
        requireReference(classes.get(MENU_BRIDGE), "append", "Lp/x6z;->c:Lp/x6z;");
        for (var method : classes.get(SETTINGS).getMethods()) {
            if (method.getName().equals("spotifi")) {
                var first = method.getImplementation().getInstructions().iterator().next();
                if (first instanceof NarrowLiteralInstruction literal && literal.getNarrowLiteral() == 1) {
                    System.out.println("Verified menu, Now Playing, lyrics, and Saved In hooks in patched APK.");
                    return;
                }
            }
        }
        throw new AssertionError("SpotiFi was not enabled in the patched APK");
    }

    private static void requireIconOnlyConnect(ClassDef type) {
        for (var method : type.getMethods()) {
            if (!method.getName().equals("a") || method.getImplementation() == null) continue;
            var code = new ArrayList<Instruction>();
            method.getImplementation().getInstructions().forEach(code::add);
            for (int index = 0; index < code.size(); index++) {
                if (!(code.get(index) instanceof ReferenceInstruction call)
                        || !call.getReference().toString().equals("Lp/u1m;-><init>(FIZ)V")
                        || !(call instanceof FiveRegisterInstruction arguments)) continue;
                for (int prior = index - 1; prior >= Math.max(0, index - 5); prior--) {
                    if (code.get(prior) instanceof NarrowLiteralInstruction literal
                            && literal.getNarrowLiteral() == (4089 & ~64)
                            && code.get(prior) instanceof OneRegisterInstruction register
                            && register.getRegisterA() == arguments.getRegisterE()) return;
                }
            }
        }
        throw new AssertionError("Now Playing Connect still enables its label");
    }

    private static void requireHiddenVideoChip(ClassDef type) {
        for (var method : type.getMethods()) {
            if (!method.getName().equals("a") || method.getImplementation() == null) continue;
            var code = new ArrayList<Instruction>();
            method.getImplementation().getInstructions().forEach(code::add);
            for (int index = 2; index < code.size(); index++) {
                if (code.get(index) instanceof NarrowLiteralInstruction label && label.getNarrowLiteral() == 0x7f12044d
                        && code.get(index - 1) instanceof ReferenceInstruction call
                        && call.getReference().toString().equals("Landroid/view/View;->setVisibility(I)V")
                        && code.get(index - 2) instanceof NarrowLiteralInstruction visibility
                        && visibility.getNarrowLiteral() == 8) return;
            }
        }
        throw new AssertionError("Switch to video is still visible");
    }

    private static void requireReference(ClassDef type, String methodName, String reference) {
        for (var method : type.getMethods()) {
            if (!method.getName().equals(methodName) || method.getImplementation() == null) continue;
            for (var instruction : method.getImplementation().getInstructions()) {
                if (instruction instanceof ReferenceInstruction candidate
                        && candidate.getReference().toString().equals(reference)) return;
            }
        }
        throw new AssertionError("Missing reference in " + type.getType() + "->" + methodName + ": " + reference);
    }
}
