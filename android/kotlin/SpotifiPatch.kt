package app.spicetify.patches.spotify.extensions

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.spicetify.patches.spotify.settings.enableSetting
import app.spicetify.patches.spotify.spotifyCompatibility
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.value.IntEncodedValue

private const val EXTENSION = "Lapp/spicetify/extension/spotify/extensions/"
private const val LYRICS = "Lcom/spotify/lyrics/fullscreenview/page/LyricsFullscreenPageActivity;"
private const val PLAYER_STATE = "Lcom/spotify/player/esperanto/proto/EsContextPlayerState\$ContextPlayerState;"
private const val OPTIONAL_INT = "Lcom/spotify/player/esperanto/proto/EsOptional\$OptionalInt64;"
private const val HEADER_LAYOUT = "Lp/pjc;->v0(Landroidx/constraintlayout/widget/ConstraintLayout;Ljava/util/List;Landroid/view/View;Ljava/util/List;)V"
private const val LYRICS_ON_CREATE = "Lp/iwe1;->onCreate(Landroid/os/Bundle;)V"

@Suppress("unused")
val spotifiPatch = bytecodePatch(
    name = "SpotiFi track controls",
    description = "Adds Love to the track menu, icon buttons to Now Playing, and lyrics that stay open between tracks.",
    default = false,
) {
    compatibleWith(spotifyCompatibility)
    dependsOn(extensionsPatch, savedInSearchPatch)

    execute {
        val stateFields = mapOf(
            "TIMESTAMP" to 1, "CONTEXT_URL" to 3, "POSITION_AS_OF_TIMESTAMP" to 11,
            "IS_PLAYING" to 13, "IS_PAUSED" to 14, "IS_BUFFERING" to 15,
        )
        for ((type, fields) in mapOf(PLAYER_STATE to stateFields, OPTIONAL_INT to mapOf("VALUE" to 1))) {
            for ((name, number) in fields) {
                val field = classDefByOrNull(type)?.staticFields?.singleOrNull { it.name == "${name}_FIELD_NUMBER" }
                if ((field?.initialValue as? IntEncodedValue)?.value != number) {
                    throw PatchException("SpotiFi player protocol changed: $type $name")
                }
            }
        }

        val lyrics = mutableClassDefBy(LYRICS).methods.single {
            it.name == "onCreate" && it.parameterTypes == listOf("Landroid/os/Bundle;")
        }
        val superCall = lyrics.implementation!!.instructions.withIndex().singleOrNull {
            (it.value.opcode == Opcode.INVOKE_SUPER || it.value.opcode == Opcode.INVOKE_SUPER_RANGE) &&
                (it.value as? ReferenceInstruction)?.reference?.toString() == LYRICS_ON_CREATE
        } ?: throw PatchException("SpotiFi could not find the lyrics activity's initialization.")

        val nowPlaying = mutableClassDefBy("Lp/lpt;").methods.single {
            it.name == "a" && it.parameterTypes == listOf("Landroid/view/LayoutInflater;", "Landroid/view/ViewGroup;")
        }
        val footerCode = nowPlaying.implementation!!.instructions
        val connect = footerCode.withIndex().singleOrNull {
            it.value is FiveRegisterInstruction && it.value.opcode == Opcode.INVOKE_DIRECT &&
                (it.value as? ReferenceInstruction)?.reference?.toString() == "Lp/u1m;-><init>(FIZ)V"
        } ?: throw PatchException("SpotiFi could not find the Now Playing Connect configuration.")
        val connectOptions = (connect.value as FiveRegisterInstruction).registerE
        val optionsIndex = connect.index - 1
        val options = footerCode[optionsIndex]
        if (options.opcode != Opcode.CONST_16 || (options as OneRegisterInstruction).registerA != connectOptions ||
            (options as NarrowLiteralInstruction).narrowLiteral != 4089) {
            throw PatchException("SpotiFi could not find the Now Playing Connect label option.")
        }
        // Clear the default that enables the label, leaving the explicit false argument in effect.
        nowPlaying.replaceInstruction(optionsIndex, "const/16 v$connectOptions, ${4089 and 64.inv()}")

        val headerLayout = nowPlaying.implementation!!.instructions.withIndex().singleOrNull {
            it.value is FiveRegisterInstruction && it.value.opcode == Opcode.INVOKE_STATIC &&
                (it.value as? ReferenceInstruction)?.reference?.toString() == HEADER_LAYOUT
        } ?: throw PatchException("SpotiFi could not find the Now Playing header layout.")
        val headerArguments = headerLayout.value as FiveRegisterInstruction
        val header = headerArguments.registerC
        val contextTitle = headerArguments.registerE
        val trailing = headerArguments.registerF

        val lyricStub = footerCode.indexOfFirst { (it as? NarrowLiteralInstruction)?.narrowLiteral == 0x7f0b09aa }
        val inlineLayout = footerCode.withIndex().firstOrNull {
            lyricStub >= 0 && it.index in (lyricStub + 1)..(lyricStub + 18) &&
                it.value is FiveRegisterInstruction &&
                (it.value as? ReferenceInstruction)?.reference?.toString() == "Lp/tus1;->t(Landroid/view/View;Landroid/view/View;)V"
        } ?: throw PatchException("SpotiFi could not find the inline lyrics slot.")
        val stockLyricsView = (inlineLayout.value as FiveRegisterInstruction).registerD
        nowPlaying.addInstructions(inlineLayout.index, """
            invoke-static {v$stockLyricsView}, ${EXTENSION}InlineLyrics;->wrap(Landroid/view/View;)Landroid/view/View;
            move-result-object v$stockLyricsView
        """.trimIndent())
        nowPlaying.addInstructions(headerLayout.index, """
            invoke-static {v$header, v$contextTitle, v$trailing}, ${EXTENSION}PlayerControls;->withPlaylistControl(Landroid/view/ViewGroup;Landroid/view/View;Ljava/util/List;)Ljava/util/List;
            move-result-object v$trailing
        """.trimIndent())

        val inlineRenderer = mutableClassDefBy("Lp/xch0;").methods.single {
            it.name == "a1" && it.parameterTypes.size == 5
        }
        val inlineModel = inlineRenderer.implementation!!.instructions.withIndex().singleOrNull {
            it.value is FiveRegisterInstruction && it.value.opcode == Opcode.INVOKE_DIRECT &&
                (it.value as? ReferenceInstruction)?.reference?.toString() ==
                "Lp/ayh0;-><init>(Lp/txh0;Lp/zxh0;Lp/en50;Lp/en50;)V"
        } ?: throw PatchException("SpotiFi could not find the inline lyrics model.")
        val inlineArguments = inlineModel.value as FiveRegisterInstruction
        val modelRegister = inlineArguments.registerD
        val configRegister = inlineArguments.registerE
        inlineRenderer.addInstructions(inlineModel.index + 1,
            "invoke-static {v$modelRegister, v$configRegister}, ${EXTENSION}InlineLyrics;->publish(Ljava/lang/Object;Ljava/lang/Object;)V")

        val chips = mutableClassDefBy("Lp/ug;").methods.single {
            it.name == "a" && it.parameterTypes == listOf("Ljava/lang/Object;", "Lp/nby;")
        }
        val chipCode = chips.implementation!!.instructions
        val (videoLabelIndex, videoLabel) = chipCode.withIndex().singleOrNull {
            (it.value as? NarrowLiteralInstruction)?.narrowLiteral == 0x7f12044d // av_switch_to_video
        } ?: throw PatchException("SpotiFi could not find the Switch to video label.")
        val videoIcon = chipCode.take(videoLabelIndex).singleOrNull {
            it.opcode == Opcode.IGET_OBJECT &&
                (it as? ReferenceInstruction)?.reference?.toString() == "Lp/ie8;->t:Landroid/graphics/drawable/Drawable;"
        } ?: throw PatchException("SpotiFi could not find the Switch to video chip.")
        val chip = (videoIcon as TwoRegisterInstruction).registerB
        val scratch = (videoLabel as OneRegisterInstruction).registerA
        // Only the Switch to video branch reaches this label load. Switch to audio still works.
        chips.addInstructions(videoLabelIndex, """
            const/16 v$scratch, 0x8
            invoke-virtual {v$chip, v$scratch}, Landroid/view/View;->setVisibility(I)V
        """.trimIndent())

        // Keep the activity's transition and superclass lifecycle. The custom view owns the lyrics
        // subscription, so Spotify's stock track-bound view model isn't started.
        lyrics.addInstructions(superCall.index + 1, """
            invoke-static/range {p0 .. p0}, ${EXTENSION}ContinuousLyrics;->open(Landroid/app/Activity;)V
            return-void
        """.trimIndent())
        // The newer Tome route constructs this page instead of launching the legacy activity.
        val lyricsPage = mutableClassDefBy("Lp/wph0;")
        if (lyricsPage.fields.none { it.name == "f" && it.type == "Landroid/app/Activity;" }) {
            throw PatchException("SpotiFi could not find the modern lyrics page's activity.")
        }
        lyricsPage.methods.single { it.name == "b" && it.returnType == "Lp/kst0;" && it.parameterTypes.isEmpty() }
            .addInstructions(0, "invoke-static/range {p0 .. p0}, ${EXTENSION}ContinuousLyrics;->redirectPage(Ljava/lang/Object;)V")
        enableSetting("spotifi")
    }
}
