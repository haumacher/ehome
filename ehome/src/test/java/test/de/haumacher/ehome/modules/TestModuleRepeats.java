/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package test.de.haumacher.ehome.modules;

import static test.de.haumacher.ehome.importer.TestEtsImport.importSample;
import static test.de.haumacher.ehome.importer.TestEtsImport.instances;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;
import test.com.top_logic.basic.module.ServiceTestSetup;
import test.com.top_logic.knowledge.KBSetup;
import test.de.haumacher.ehome.importer.SharedData;

import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.wrap.person.PersonManager;
import com.top_logic.layout.provider.LabelProviderService;
import com.top_logic.model.TLObject;
import com.top_logic.util.error.TopLogicException;
import com.top_logic.util.model.ModelService;

import de.haumacher.ehome.model.catalog.Product;
import de.haumacher.ehome.model.catalog.ProgramAssignment;
import de.haumacher.ehome.model.operational.Allocator;
import de.haumacher.ehome.model.operational.EnumerationType;
import de.haumacher.ehome.model.operational.Location;
import de.haumacher.ehome.model.operational.ModuleArgument;
import de.haumacher.ehome.model.operational.NumericType;
import de.haumacher.ehome.model.operational.Parameter;
import de.haumacher.ehome.model.operational.ParameterType;
import de.haumacher.ehome.model.operational.ParameterView;
import de.haumacher.ehome.model.operational.PlacementArgument;
import de.haumacher.ehome.model.operational.Pointer;
import de.haumacher.ehome.model.operational.Program;
import de.haumacher.ehome.model.operational.TextType;
import de.haumacher.ehome.model.operational.TimeType;
import de.haumacher.ehome.modules.InstanceInfo;
import de.haumacher.ehome.modules.ModuleInstances;
import de.haumacher.ehome.modules.ModuleParts;
import de.haumacher.ehome.planning.DevicePlanning;
import de.haumacher.ehome.programming.DeviceConfiguration;
import de.haumacher.ehome.programming.DeviceSettings;

/**
 * Repeats, allocators, sub-modules and arguments on top of a base (haumacher/ehome #119): the
 * artificial product file <code>src/test/fixtures/TestModuleRepeats.knxprod</code> (made by
 * <code>src/test/fixtures/make-fixtures.py</code>), program <code>M-0008_A-FF90-01-0000</code>: the
 * channels (module <code>MD-1</code>) repeated by the hidden parameter <code>P-1</code>, which an
 * assignment sets from a visible reference to it (haumacher/ehome #142), in each channel the scenes,
 * sequences and standby entries (sub-modules <code>SM-1</code> to <code>SM-3</code>), each switched on
 * by a parameter of the channel and repeated by another, and ten allocators (three of the program for
 * the channels, seven of the channel module for its sub-modules, on top of the channel's offsets and
 * objects; the channel's number passed to the standby entries as a value on top of an argument).
 *
 * <p>
 * Without hardware: a device planned in E-Home, with different counts of scenes, sequences and standby
 * entries. The program has one channel (its type allows 1 to 1, a second channel is refused), so
 * different scene counts per channel are a matter of the artificial fixture of
 * <code>TestDynamicModules</code>. The instances must follow the ID scheme of KNX, the values of each
 * allocator must advance by the Allocates of their arguments (no two instances overlap) and stay
 * within its limit, the parameters in effect must lie inside their segment, and a count change
 * recomputes the instances.
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestModuleRepeats extends BasicTestCase {

	private static final String FILE = "src/test/fixtures/TestModuleRepeats.knxprod";

	private static final String PROGRAM = "M-0008_A-FF90-01-0000";

	private static final String P = PROGRAM + "_";

	private static final String ASSIGNMENT = "M-0008_H-TEST.20WIEDERHOLUNG-1_HP-FF90-01-0000";

	private static final Pattern INSTANCE = Pattern.compile(
		"MD-\\d+_M-\\d+_MI-\\d+(-\\d+)*(_SM-\\d+_M-\\d+_MI-\\d+(-\\d+)*)*");

	private static final Pattern REPEAT_INDEX = Pattern.compile("\\d+x\\d+( \\d+x\\d+)*");

	public void testChannels() throws Exception {
		List<TLObject> before = instances("ehome.project:Project");
		// The samples' master data first, which the product file's program refers to.
		importSample("samples/Test.knxproj");
		assertEquals(List.of(), ModuleFixtures.importProduct(FILE));
		Program program = program();
		assertFalse(program.getUsesModules());
		assertEquals(1, program.getModules().size());
		assertEquals(3, program.getModules().get(0).getModules().size());
		assertEquals(3, program.getAllocators().size());
		assertEquals(7, program.getModules().get(0).getAllocators().size());

		try {
			TLObject line = SharedData.within("ehome.physical:Line", SharedData.newProjects(before)).get(0);
			TLObject device;
			try (Transaction tx = kb().beginTransaction()) {
				TLObject assignment = assignment();
				TLObject variant = ((Product) assignment.tContainer()).getVariants().iterator().next();
				device = DevicePlanning.create(line, variant, assignment, Integer.valueOf(20), "TEST Wiederholung", null);
				tx.commit();
			}
			// The program has one channel (its type allows 1 to 1): a second is refused.
			try {
				set(device, P + "P-1_R-1", 2);
				fail("The program has one channel.");
			} catch (TopLogicException ex) {
				// Expected.
			}
			String channel = "MD-1_M-1_MI-1_";
			// Scenes, sequences and standby switched on in the channel, then their counts.
			set(device, P + channel + "P-1_R-1", 1);
			set(device, P + channel + "P-2_R-1", 1);
			set(device, P + channel + "P-3_R-1", 1);
			set(device, P + channel + "P-4_R-1", 3);
			set(device, P + channel + "P-5_R-1", 2);
			set(device, P + channel + "P-6_R-1", 2);
			checkLayout(device);
			assertEquals(1 + 3 + 2 + 2, new DeviceConfiguration(device).getInstances().size());
			// The channel from the program's allocators (Kanal_parameter Start 40, Kanal_objekte Start 5,
			// Kanal_nummer Start 1), its scenes from the channel's on top of the channel's offset
			// (Szene_parameter Start 10, Allocates 40), its sequences likewise (Sequenz_parameter Start 330,
			// Allocates 20), its standby entries on top of the channel's offset (Standby_parameter Start 420,
			// Allocates 6) and objects (Standby_objekte Start 2), with the channel's number (0 on top of it).
			Map<String, String> channels = subModules(device, "MD-1_M-1_MI-1");
			assertEquals("[40, 5, 1]", channels.get("MD-1_M-1_MI-1"));
			Map<String, String> scenesOf3 = subModules(device, channel + "SM-1_");
			assertEquals(scenesOf3.toString(), Set.of("[1, 50]", "[2, 90]", "[3, 130]"), Set.copyOf(scenesOf3.values()));
			Map<String, String> sequences = subModules(device, channel + "SM-2_");
			assertEquals(Set.of("[1, 370]", "[2, 390]"), Set.copyOf(sequences.values()));
			Map<String, String> standby = subModules(device, channel + "SM-3_");
			assertEquals(Set.of("[1, 460, 7, 1]", "[2, 466, 8, 1]"), Set.copyOf(standby.values()));

			// Five scenes: scenes 4 and 5 follow the first three, sequences and standby are unchanged
			// (each sub-module has allocators of its own).
			set(device, P + channel + "P-4_R-1", 5);
			checkLayout(device);
			Map<String, String> scenes = subModules(device, channel + "SM-1_");
			assertEquals(scenes.toString(), Set.of("[1, 50]", "[2, 90]", "[3, 130]", "[4, 170]", "[5, 210]"),
				Set.copyOf(scenes.values()));
			assertEquals(sequences, subModules(device, channel + "SM-2_"));
			assertEquals(standby, subModules(device, channel + "SM-3_"));

			// One scene: the others are no longer in effect, kept.
			set(device, P + channel + "P-4_R-1", 1);
			checkLayout(device);
			assertEquals(1, subModules(device, channel + "SM-1_").size());
			assertEquals(4, ModuleInstances.stored(device).stream()
				.filter(i -> Boolean.FALSE.equals(i.tValueByName(ModuleInstances.ACTIVE))).count());

			// Scenes switched off: no scene in effect, all five kept.
			set(device, P + channel + "P-1_R-1", 0);
			checkLayout(device);
			assertEquals(Map.of(), subModules(device, channel + "SM-1_"));
			assertEquals(5, ModuleInstances.stored(device).stream()
				.filter(i -> Boolean.FALSE.equals(i.tValueByName(ModuleInstances.ACTIVE))).count());
		} finally {
			SharedData.deleteProjects(SharedData.newProjects(before));
		}
	}

	/**
	 * The instances in effect follow the ID scheme, the values of the allocators do not overlap and
	 * stay within their limits, and the parameters in effect lie inside their segment.
	 */
	private static void checkLayout(TLObject device) {
		DeviceConfiguration configuration = new DeviceConfiguration(device);
		assertEquals(List.of(), configuration.getModuleProblems());
		List<InstanceInfo> instances = configuration.getInstances();
		Map<Object, List<long[]>> allocations = new HashMap<>();
		for (InstanceInfo instance : instances) {
			assertTrue(instance.getId(), INSTANCE.matcher(instance.getId()).matches());
			assertTrue(instance.getRepeatIndex(), REPEAT_INDEX.matcher(instance.getRepeatIndex()).matches());
			// One entry per enclosing repeat and module: 2 for a channel, 4 for a sub-module of it.
			assertEquals(instance.getId(), instance.getParent() == null ? 2 : 4,
				instance.getRepeatIndex().split(" ").length);
			for (PlacementArgument argument : instance.getPlacement().getArguments()) {
				Allocator allocator = argument.getAllocator();
				if (allocator == null) {
					continue;
				}
				ModuleArgument definition = argument.getArgument();
				long value = InstanceInfo.parse(instance.value(definition));
				long base = argument.getBase() == null ? 0 : instance.getParent().number(argument.getBase());
				long relative = value - base;
				assertTrue(allocator.getName() + " " + relative, relative <= allocator.getMaxInclusive().longValue());
				assertTrue(allocator.getName() + " " + relative, relative >= allocator.getStart().longValue());
				long step = definition.getAllocates() == null ? 1 : definition.getAllocates().longValue();
				Object key = ModuleParts.definitionOf(allocator) == null ? allocator
					: List.of(allocator, instance.getParent().getId());
				allocations.computeIfAbsent(key, x -> new ArrayList<>()).add(new long[] { value, step });
			}
		}
		for (Map.Entry<Object, List<long[]>> entry : allocations.entrySet()) {
			List<long[]> values = new ArrayList<>(entry.getValue());
			values.sort((a, b) -> Long.compare(a[0], b[0]));
			for (int n = 1; n < values.size(); n++) {
				assertTrue(entry.getKey() + ": " + values.get(n - 1)[0] + " + " + values.get(n - 1)[1] + " > "
					+ values.get(n)[0], values.get(n - 1)[0] + values.get(n - 1)[1] <= values.get(n)[0]);
			}
		}
		for (Parameter parameter : configuration.getActiveViews().keySet()) {
			Location location = parameter.getAddress();
			if (location instanceof Pointer pointer) {
				int bits = location.getBits() != null ? location.getBits().intValue() : bits(parameter);
				int end = location.getByteOffset() + (location.getBitOffset() + bits + 7) / 8;
				assertTrue(ModuleParts.partId(parameter) + " ends at " + end,
					end <= pointer.getSegment().getSize().intValue());
			}
		}
	}

	private static int bits(Parameter parameter) {
		ParameterType type = parameter.getType();
		if (type instanceof NumericType numeric) {
			return numeric.getBits();
		}
		if (type instanceof EnumerationType enumeration) {
			return enumeration.getBits();
		}
		if (type instanceof TextType text) {
			return text.getBits();
		}
		if (type instanceof TimeType time) {
			return time.getBits();
		}
		return 8;
	}

	/**
	 * The instances in effect whose IDs begin as given, with their arguments.
	 */
	private static Map<String, String> subModules(TLObject device, String prefix) {
		Map<String, String> result = new HashMap<>();
		for (InstanceInfo instance : new DeviceConfiguration(device).getInstances()) {
			if (instance.getId().startsWith(prefix)) {
				result.put(instance.getId(), instance.getValues().values().toString());
			}
		}
		return result;
	}

	/**
	 * Sets the value of the given placement (by its ID in the device) through the editor where it is
	 * shown. The channel count <code>P-1_R-1</code> is not: its parameter is not shown (access None),
	 * the program sets it from the placement <code>P-1_R-2</code> by an <code>Assign</code>
	 * (haumacher/ehome #142); it is set as a restore of a value does, which checks the value against its
	 * type.
	 */
	private static void set(TLObject device, String id, int value) {
		DeviceConfiguration configuration = new DeviceConfiguration(device);
		ParameterView view = null;
		for (Object item : configuration.getShownItems().keySet()) {
			if (item instanceof ParameterView candidate && id.equals(ModuleParts.partId(candidate))) {
				view = candidate;
			}
		}
		try (Transaction tx = kb().beginTransaction()) {
			if (view != null) {
				DeviceSettings.setValue(device, view, Integer.valueOf(value));
			} else {
				DeviceSettings.restoreValue(device, hidden(configuration, id), Integer.valueOf(value));
			}
			tx.commit();
		}
	}

	private static ParameterView hidden(DeviceConfiguration configuration, String id) {
		Program program = configuration.getProgram();
		for (Parameter parameter : program.getParameters()) {
			for (ParameterView view : parameter.getViews()) {
				if (id.equals(view.getExtId())) {
					return view;
				}
			}
		}
		for (InstanceInfo instance : configuration.getInstances()) {
			for (Parameter parameter : instance.getDefinition().getParameters()) {
				for (ParameterView view : parameter.getViews()) {
					ParameterView placed = (ParameterView) ModuleParts.wrap(view, instance);
					if (id.equals(ModuleParts.partId(placed))) {
						return placed;
					}
				}
			}
		}
		fail("No placement " + id);
		return null;
	}

	private static TLObject assignment() {
		return instances("ehome.catalog:ProgramAssignment").stream()
			.filter(a -> ASSIGNMENT.equals(((ProgramAssignment) a).getExtId())).findFirst().orElseThrow();
	}

	private static Program program() {
		return (Program) instances("ehome.operational:Program").stream()
			.filter(p -> PROGRAM.equals(((Program) p).getExtId())).findFirst().orElseThrow();
	}

	private static KnowledgeBase kb() {
		return PersistencyLayer.getKnowledgeBase();
	}

	public static Test suite() {
		return KBSetup.getSingleKBTest(ServiceTestSetup.createSetup(TestModuleRepeats.class,
			ModelService.Module.INSTANCE, LabelProviderService.Module.INSTANCE, PersonManager.Module.INSTANCE));
	}

}
