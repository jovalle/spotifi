import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.writer.io.FileDataStore;
import com.android.tools.smali.dexlib2.writer.pool.DexPool;
import com.android.tools.smali.smali.Smali;
import com.android.tools.smali.smali.SmaliOptions;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

/** Replaces the changed classes while retaining upstream's bundled Android dependencies. */
class DexOverlay {
    public static void main(String[] args) throws Exception {
        if ("assemble".equals(args[0])) {
            var options = new SmaliOptions();
            options.apiLevel = 24;
            options.outputDexFile = args[2];
            if (!Smali.assemble(options, args[1])) throw new IllegalStateException("Cannot assemble menu bridge");
            return;
        }
        var base = DexFileFactory.loadDexFile(new File(args[0]), null);
        var delta = DexFileFactory.loadDexFile(new File(args[1]), null);
        Map<String, ClassDef> classes = new LinkedHashMap<>();
        for (ClassDef type : base.getClasses()) classes.put(type.getType(), type);
        for (ClassDef type : delta.getClasses()) classes.put(type.getType(), type);
        var pool = new DexPool(base.getOpcodes());
        for (ClassDef type : classes.values()) pool.internClass(type);
        var output = new FileDataStore(new File(args[2]));
        try {
            pool.writeTo(output);
        } finally {
            output.close();
        }
    }
}
