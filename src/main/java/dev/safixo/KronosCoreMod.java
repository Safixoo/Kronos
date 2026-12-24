package dev.safixo;

import cpw.mods.fml.relauncher.IFMLLoadingPlugin;
import dev.safixo.core.BlockTransformer;
import dev.safixo.core.HookUtils;
import dev.safixo.core.KronosAccessTransformer;
import dev.safixo.core.KronosTransformer;
import net.minecraft.launchwrapper.Launch;

import java.util.Map;

@IFMLLoadingPlugin.Name("kronos")
@IFMLLoadingPlugin.MCVersion("1.6.4")
@IFMLLoadingPlugin.SortingIndex(Integer.MAX_VALUE)
public class KronosCoreMod implements IFMLLoadingPlugin {
	public static boolean IN_DEV = "dev".equals(System.getProperty("kronos.environment"));

	static {
		HookUtils.init();
		BlockTransformer.setupFields();
	}

	@Override
	public String[] getLibraryRequestClass() {
		return null;
	}

	@Override
	public String[] getASMTransformerClass() {
		return new String[] {
			KronosTransformer.class.getName(),
			BlockTransformer.class.getName(),
			KronosAccessTransformer.class.getName()
		};
	}

	@Override
	public String getModContainerClass() {
		return null;
	}

	@Override
	public String getSetupClass() {
		return null;
	}

	@Override
	public void injectData(Map<String, Object> map) {

	}
}
