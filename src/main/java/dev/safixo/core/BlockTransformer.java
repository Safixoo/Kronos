package dev.safixo.core;

import cpw.mods.fml.common.asm.transformers.deobf.FMLDeobfuscatingRemapper;
import dev.safixo.KronosCoreMod;
import net.minecraft.launchwrapper.IClassTransformer;
import net.minecraft.launchwrapper.Launch;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

import java.util.HashMap;
import java.util.HashSet;

import static org.objectweb.asm.Opcodes.*;

public class BlockTransformer implements IClassTransformer {
	static HashSet<String> BLOCK_TYPES;

	public static String MINX_SRG = "field_72026_ch";
	public static String MINY_SRG = "field_72023_ci";
	public static String MINZ_SRG = "field_72024_cj";

	public static String MAXX_SRG = "field_72021_ck";
	public static String MAXY_SRG = "field_72022_cl";
	public static String MAXZ_SRG = "field_72019_cm";

	public static HashMap<String, String> FIELDS;

	private byte[] currentBytes;

	public static void setupFields() {
		if (FIELDS != null) {
			return;
		}

		FIELDS = new HashMap<>();

		if (!KronosCoreMod.IN_DEV) {
			FIELDS.put(MINX_SRG, "minX");
			FIELDS.put(MINY_SRG, "minY");
			FIELDS.put(MINZ_SRG, "minZ");

			FIELDS.put(MAXX_SRG, "maxX");
			FIELDS.put(MAXY_SRG, "maxY");
			FIELDS.put(MAXZ_SRG, "maxZ");
		} else {
			FIELDS.put("minX", "minX");
			FIELDS.put("minY", "minY");
			FIELDS.put("minZ", "minZ");
			FIELDS.put("maxX", "maxX");
			FIELDS.put("maxY", "maxY");
			FIELDS.put("maxZ", "maxZ");
		}
	}

	@Override
	public byte[] transform(String name, String transformedName, byte[] basicClass) {
		this.currentBytes = basicClass;

		if (this.startBlockCollection()) {
			this.redirectAsyncBlocksCalls();
		}

		byte[] classBytes = this.currentBytes;
		this.currentBytes = null;

		return classBytes;
	}

	private void redirectAsyncBlocksCalls() {
		ClassReader reader = new ClassReader(this.currentBytes);
		ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);

		ClassNode classNode = new ClassNode();
		reader.accept(classNode, 0);

		for (int i = 0; i < classNode.methods.size(); i++) {
			MethodNode node = (MethodNode) classNode.methods.get(i);

			InsnList inns = node.instructions;
			AbstractInsnNode insn = inns.getFirst();

			while (insn != null) {
				int opcode = insn.getOpcode();

				if (opcode == GETFIELD || opcode == PUTFIELD) {
					FieldInsnNode m = (FieldInsnNode) insn;

					if (classNode.name.equals(m.owner) && FIELDS.containsKey(m.name)) {
						String fieldCanon = FIELDS.get(FMLDeobfuscatingRemapper.INSTANCE.mapFieldName(m.owner, m.name, m.desc));

						String name;
						String desc;

						if (opcode == GETFIELD) {
							name = "get" + getField(fieldCanon);
							desc = "(Lnet/minecraft/block/Block;)D";
						} else {
							name = "set" + getField(fieldCanon);
							desc = "(Lnet/minecraft/block/Block;D)V";
						}

						node.instructions.set(m, new MethodInsnNode(INVOKESTATIC, KronosTransformer.ASYNC_BLOCK_HOOK, name, desc));
					}

				}
				insn = insn.getNext();
			}
		}

		classNode.accept(writer);
		this.currentBytes = writer.toByteArray();
	}

	public static boolean isField(String name) {
		switch (name) {
			case "minX":
			case "minY":
			case "minZ":
			case "maxX":
			case "maxY":
			case "maxZ": return true;
			default:
				return false;
		}
	}

	public static String getField(String name) {
		switch (name) {
			case "minX": return "MinX";
			case "minY": return "MinY";
			case "minZ": return "MinZ";
			case "maxX": return "MaxX";
			case "maxY": return "MaxY";
			case "maxZ": return "MaxZ";
			default:
				return null;
		}
	}

	public static byte[] setupAsyncFields(ClassNode classNode) {
		addField(classNode, "minXMT");
		addField(classNode, "minYMT");
		addField(classNode, "minZMT");

		addField(classNode, "maxXMT");
		addField(classNode, "maxYMT");
		addField(classNode, "maxZMT");

		ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
		classNode.accept(writer);

		return writer.toByteArray();
	}

	private static final Double NULL_DOUBLE = (double) 0;

	private static void addField(ClassNode classNode, String name) {
		classNode.visitField(Opcodes.ACC_PUBLIC, name, "D", null, NULL_DOUBLE);
	}

	private boolean startBlockCollection() {
		String blockClass = "net/minecraft/block/Block";

		if (BLOCK_TYPES == null) {
			BLOCK_TYPES = new HashSet<>();
			BLOCK_TYPES.add(blockClass);
		}

		ClassReader reader = new ClassReader(this.currentBytes);
		ClassNode classNode = new ClassNode();
		reader.accept(classNode, 0);

		if (classNode.name.equals(blockClass)) {
			this.currentBytes = setupAsyncFields(classNode);
		}

		if (BLOCK_TYPES.contains(classNode.superName)) {
			BLOCK_TYPES.add(classNode.name);
			return true;
		}

		return false;
	}
}
