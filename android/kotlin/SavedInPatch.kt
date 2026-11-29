package app.spicetify.patches.spotify.extensions

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction

private const val SEARCH = "Lapp/spicetify/extension/spotify/extensions/SavedInSearch;"
private const val FOLDERS = "Lapp/spicetify/extension/spotify/extensions/SavedInFolders;"

internal val savedInSearchPatch = bytecodePatch {
    execute {
        val requests = mutableClassDefBy("Lp/f12;")
        val requestHeader = requests.methods.single {
            it.name == "c" && it.returnType == "Lp/azq1;" && it.parameterTypes.isEmpty()
        }
        val setFilter = requestHeader.implementation!!.instructions.withIndex().singleOrNull {
            it.value is FiveRegisterInstruction &&
                (it.value as? ReferenceInstruction)?.reference?.toString() == "Lp/azq1;->M(Ljava/lang/String;)V"
        } ?: throw PatchException("SpotiFi could not find the Saved In library query.")
        val requestText = (setFilter.value as FiveRegisterInstruction).registerD
        requestHeader.addInstructions(setFilter.index, "const-string v$requestText, \"\"")

        // Load descendants for both browse and search. The picker groups them locally.
        for (method in listOf(requestHeader, requests.methods.single { it.name == "a" })) {
            val loadAll = method.implementation!!.instructions.withIndex().single {
                (it.value as? ReferenceInstruction)?.reference?.toString() == "Lp/azq1;->s(Z)V"
            }
            val flag = (loadAll.value as FiveRegisterInstruction).registerD
            method.addInstructions(loadAll.index, "const/4 v$flag, 0x1")
        }
        val curated = requests.methods.single { it.name == "b" }
        val sortOverride = curated.implementation!!.instructions.indexOfFirst {
            (it as? ReferenceInstruction)?.reference?.toString() == "Lp/azq1;->J(Lp/dwq1;)V"
        }
        if (sortOverride < 0) throw PatchException("SpotiFi could not find the Saved In curated sort override.")
        curated.replaceInstruction(sortOverride, "nop")

        val requestFlow = mutableClassDefBy("Lp/xdu0;").methods.single {
            it.name == "a" && it.parameterTypes == listOf("Lp/f12;", "Lp/yq20;")
        }
        val queryRead = requestFlow.implementation!!.instructions.withIndex().singleOrNull {
            (it.value as? ReferenceInstruction)?.reference?.toString() ==
                "Lspotify/your_library/esperanto/proto/YourLibraryRequestHeader;->q()Ljava/lang/String;"
        } ?: throw PatchException("SpotiFi could not find the Saved In pagination check.")
        val queryResult = requestFlow.implementation!!.instructions[queryRead.index + 1]
        if (queryResult.opcode != Opcode.MOVE_RESULT_OBJECT) throw PatchException("SpotiFi could not read the Saved In query.")
        val queryStatus = (queryResult as OneRegisterInstruction).registerA
        // Use the full-results path even when the request has no server-side query.
        requestFlow.addInstructions(queryRead.index + 2, "const-string v$queryStatus, \" \"")

        mutableClassDefBy("Lp/q5k0;").methods.single {
            it.name == "s" && it.parameterTypes == listOf("Ljava/util/List;", "Z", "Z")
        }.addInstructions(0, "invoke-static/range {p1 .. p1}, $SEARCH->captureFolders(Ljava/util/List;)V")

        val results = mutableClassDefBy("Lp/bx1;").methods.single {
            it.name == "i" && it.parameterTypes == listOf("Lp/cq1;")
        }
        val code = results.implementation!!.instructions
        val lists = listOf("Lp/cq1;->c:Ljava/util/List;", "Lp/cq1;->d:Ljava/util/List;").map { field ->
            code.filterIsInstance<TwoRegisterInstruction>().singleOrNull {
                it.opcode == Opcode.IGET_OBJECT && (it as? ReferenceInstruction)?.reference?.toString() == field
            }?.registerA ?: throw PatchException("SpotiFi could not find both Saved In result sections.")
        }
        val merge = code.withIndex().firstOrNull {
            it.value is TwoRegisterInstruction && it.value.opcode == Opcode.IGET_OBJECT &&
                (it.value as? ReferenceInstruction)?.reference?.toString() == "Lp/bx1;->m:Lp/e12;"
        } ?: throw PatchException("SpotiFi could not find the Saved In result merge.")
        val stateRead = merge.value as TwoRegisterInstruction
        val query = stateRead.registerA
        val state = stateRead.registerB
        val (saved, destinations) = lists
        results.addInstructions(merge.index, """
            iget-object v$query, v$state, Lp/bx1;->a:Ljava/lang/String;
            invoke-static {v$query, v$saved, v$destinations}, $FOLDERS->sections(Ljava/lang/String;Ljava/util/List;Ljava/util/List;)[Ljava/util/List;
            move-result-object v$query
            const/4 v$saved, 0x0
            aget-object v$saved, v$query, v$saved
            const/4 v$destinations, 0x1
            aget-object v$destinations, v$query, v$destinations
        """.trimIndent())

        val pickerLayout = mutableClassDefBy("Lp/ajp;").methods.single {
            it.name == "l" && it.parameterTypes == listOf("Lp/hw1;")
        }
        val buildSections = pickerLayout.implementation!!.instructions.withIndex().single {
            (it.value as? ReferenceInstruction)?.reference?.toString() == "Lp/tsq0;->c(Ljava/lang/Object;)Lp/j0a0;"
        }
        val model = (buildSections.value as FiveRegisterInstruction).registerD
        val sectionList = (pickerLayout.implementation!!.instructions[buildSections.index + 1] as OneRegisterInstruction).registerA
        pickerLayout.addInstructions(buildSections.index + 2, """
            invoke-static {v$sectionList, v$model}, $FOLDERS->withRadioSource(Ljava/util/List;Ljava/lang/Object;)Ljava/util/List;
            move-result-object v$sectionList
            check-cast v$sectionList, Lp/j0a0;
        """.trimIndent())

        val rows = mutableClassDefBy("Lp/flt1;")
        rows.methods.single {
            it.name == "p" && it.returnType == "Lp/fw1;"
        }.addInstructions(0, """
            invoke-static/range {p0 .. p2}, $FOLDERS->mark(Ljava/lang/Object;Ljava/lang/String;Ljava/util/List;)V
        """.trimIndent())
        for (type in listOf("Lp/k1f0;", "Lp/e0;", "Lp/no1;")) {
            for (method in mutableClassDefBy(type).methods) {
                val reads = method.implementation?.instructions?.withIndex()?.filter {
                    it.value.opcode == Opcode.IGET_OBJECT &&
                        (it.value as? ReferenceInstruction)?.reference?.toString() == "Lp/k1f0;->f:Lp/j0a0;"
                }.orEmpty()
                for ((index, read) in reads.reversed()) {
                    val list = (read as TwoRegisterInstruction).registerA
                    method.addInstructions(index + 1, """
                        invoke-static/range {v$list .. v$list}, $FOLDERS->visible(Ljava/util/List;)Ljava/util/List;
                        move-result-object v$list
                        check-cast v$list, Lp/j0a0;
                    """.trimIndent())
                }
            }
        }
        rows.methods.single {
            it.name == "k" && it.parameterTypes.getOrNull(1) == "Lp/pv1;"
        }.addInstructionsWithLabels(0, """
            invoke-static/range {p1 .. p1}, $FOLDERS->indent(Ljava/lang/Object;)F
            move-result v1
            const/4 v2, 0x0
            cmpl-float v3, v1, v2
            if-eqz v3, :unchanged
            move-object/from16 v0, p6
            const/4 v3, 0x0
            const/4 v4, 0x0
            invoke-static {v0, v1, v2, v3, v4}, Lp/n6s1;->D(Lp/xzo0;FFFF)Lp/xzo0;
            move-result-object v0
            move-object/16 p6, v0
            :unchanged
            nop
        """.trimIndent())

        val folderClick = mutableClassDefBy("Lp/j32;").methods.single {
            it.name == "invoke" && it.parameterTypes.isEmpty()
        }
        val folderCast = folderClick.implementation!!.instructions.withIndex().single {
            it.value.opcode == Opcode.CHECK_CAST &&
                (it.value as? ReferenceInstruction)?.reference?.toString() == "Lp/ov1;"
        }
        val folder = (folderCast.value as OneRegisterInstruction).registerA
        folderClick.addInstructionsWithLabels(folderCast.index + 1, """
            invoke-static/range {v$folder .. v$folder}, $FOLDERS->toggle(Ljava/lang/Object;)Z
            move-result v2
            if-eqz v2, :native
            sget-object v2, Lp/zel1;->a:Lp/zel1;
            return-object v2
            :native
            nop
        """.trimIndent())

        val sortSheet = mutableClassDefBy("Lp/i02;").methods.single {
            it.name == "n1" && it.returnType == "Landroid/view/View;"
        }
        val sortView = sortSheet.implementation!!.instructions.withIndex().single {
            it.value.opcode == Opcode.RETURN_OBJECT
        }
        val view = (sortView.value as OneRegisterInstruction).registerA
        sortSheet.addInstructions(sortView.index,
            "invoke-static/range {v$view .. v$view}, $FOLDERS->addSortOption(Landroid/view/View;)V")
    }
}
