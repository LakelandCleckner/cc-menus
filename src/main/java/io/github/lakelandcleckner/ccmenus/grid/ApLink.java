package io.github.lakelandcleckner.ccmenus.grid;

import de.srendi.advancedperipherals.common.util.DataComponentUtil;
import de.srendi.advancedperipherals.common.util.FingerprintUtil;
import java.util.Map;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentPatch;

/** Advanced Peripherals' own component <-> Lua conversion, so items round-trip exactly like the RS Bridge gives them. */
final class ApLink {
    private ApLink() {}
    static DataComponentPatch patch(Map<?, ?> components, RegistryAccess ra) throws Exception {
        return DataComponentUtil.luaToPatch(components, ra);
    }
    static Object toLua(DataComponentPatch p, RegistryAccess ra) { return DataComponentUtil.patchToLua(p, ra); }
    static String hash(DataComponentPatch p) { return FingerprintUtil.hash(p); }
}
