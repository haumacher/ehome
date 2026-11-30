/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package test.de.haumacher.ehome.modules;

import static test.de.haumacher.ehome.importer.TestEtsImport.importSample;
import static test.de.haumacher.ehome.importer.TestEtsImport.instances;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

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
import com.top_logic.util.model.ModelService;

import de.haumacher.ehome.model.catalog.Product;
import de.haumacher.ehome.model.catalog.ProgramAssignment;
import de.haumacher.ehome.model.operational.EnumerationValue;
import de.haumacher.ehome.model.operational.ModuleArgument;
import de.haumacher.ehome.model.operational.ModuleDefinition;
import de.haumacher.ehome.model.operational.Parameter;
import de.haumacher.ehome.model.operational.ParameterView;
import de.haumacher.ehome.model.operational.Program;
import de.haumacher.ehome.modules.InstanceInfo;
import de.haumacher.ehome.modules.ModuleParts;
import de.haumacher.ehome.planning.DevicePlanning;
import de.haumacher.ehome.programming.DeviceConfiguration;
import de.haumacher.ehome.programming.DeviceSettings;

/**
 * A parameter of a module definition whose value is based on an argument (ETS:
 * <code>Parameter@BaseValue</code>): the artificial product file
 * <code>src/test/fixtures/TestModuleBaseValue.knxprod</code> (made by
 * <code>src/test/fixtures/make-fixtures.py</code>), program <code>M-0008_A-FF91-01-0000</code>.
 *
 * <p>
 * The program places its channel module (<code>MD-1</code>, argument <code>Kanal</code> from the
 * allocator <code>L-3</code>, Start 1) in a switch on the kind of its base module, inside a switch on
 * the same parameter (<code>&gt;0</code>, then <code>1</code>): three times by a repeat of a fixed
 * count, then once more with a fixed object number. The module has the read-only parameter
 * "Kanalnummer" (<code>MD-1_P-1</code>, <code>Value="0" BaseValue="..._MD-1_A-3"</code>, no memory):
 * its value in an instance is the channel's number, and the module's parameter "Einstellungen von
 * Kanal 1 übernehmen" (<code>MD-1_P-2_R-1</code>, hidden) is in effect only where it is greater than 1.
 * Its read-only parameter "Kanalart" (<code>MD-1_P-3</code>) of an enumeration with the entries 0 to 4
 * has the same base: its choice in an instance is the entry of the channel's number.
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestModuleBaseValue extends BasicTestCase {

	private static final String FILE = "src/test/fixtures/TestModuleBaseValue.knxprod";

	private static final String PROGRAM = "M-0008_A-FF91-01-0000";

	private static final String P = PROGRAM + "_";

	private static final String ASSIGNMENT = "M-0008_H-TEST.20MODULBASIS-1_HP-FF91-01-0000";

	public void testChannelNumber() throws Exception {
		List<TLObject> before = instances("ehome.project:Project");
		// The samples' master data first, which the product file's program refers to.
		importSample("samples/Test.knxproj");
		assertEquals(List.of(), ModuleFixtures.importProduct(FILE));
		Program program = program();
		assertFalse(program.getUsesModules());
		ModuleDefinition channel = program.getModules().stream()
			.filter(m -> (P + "MD-1").equals(m.getExtId())).findFirst().orElseThrow();
		ModuleArgument number = channel.getArguments().stream().filter(a -> "Kanal".equals(a.getName())).findFirst()
			.orElseThrow();
		Parameter mirror = parameter(channel, "MD-1_P-1");
		Parameter kind = parameter(channel, "MD-1_P-3");
		assertSame(number, mirror.getBase());
		assertSame(number, kind.getBase());

		try {
			TLObject line = SharedData.within("ehome.physical:Line", SharedData.newProjects(before)).get(0);
			TLObject device;
			try (Transaction tx = kb().beginTransaction()) {
				TLObject assignment = assignment();
				TLObject variant = ((Product) assignment.tContainer()).getVariants().iterator().next();
				device = DevicePlanning.create(line, variant, assignment, Integer.valueOf(20), "TEST Modulbasis", null);
				tx.commit();
			}
			// Without a base module, no channel.
			assertEquals(List.of(), new DeviceConfiguration(device).getInstances());
			// The kind of the base module: Aktor.
			set(device, P + "P-1_R-1", 1);

			DeviceConfiguration configuration = new DeviceConfiguration(device);
			assertEquals(List.of(), configuration.getModuleProblems());
			Map<String, String> channels = new TreeMap<>();
			Map<String, String> kinds = new TreeMap<>();
			List<String> copies = new ArrayList<>();
			for (InstanceInfo instance : configuration.getInstances()) {
				if (instance.getDefinition() != channel) {
					continue;
				}
				String channelNumber = instance.getValues().get(number);
				ParameterView view = (ParameterView) ModuleParts.wrap(mirror.getViews().iterator().next(), instance);
				channels.put(channelNumber, configuration.value(view));
				ParameterView kindView = (ParameterView) ModuleParts.wrap(kind.getViews().iterator().next(), instance);
				EnumerationValue choice = ((Parameter) ModuleParts.wrap(kind, instance)).getChoice();
				kinds.put(channelNumber, configuration.value(kindView) + " " + choice.getValue() + " " + choice.getName());
			}
			for (ParameterView view : configuration.getActiveViews().values()) {
				if (ModuleParts.partId(view).matches(".*_MD-1_M-\\d+_MI-\\d+_P-2_R-1")) {
					copies.add(ModuleParts.instance(view).getValues().get(number));
				}
			}
			// Four channels, the value of the mirror the channel number.
			assertEquals(Map.of("1", "1", "2", "2", "3", "3", "4", "4"), channels);
			// The enumeration: the entry of the channel's number.
			assertEquals(Map.of("1", "1 1 Kanal 1", "2", "2 2 Kanal 2", "3", "3 3 Kanal 3", "4", "4 4 Kanal 4"), kinds);
			// "Take from channel 1" in effect in every channel but channel 1.
			assertEquals(List.of("2", "3", "4"), copies.stream().sorted().toList());
		} finally {
			SharedData.deleteProjects(SharedData.newProjects(before));
		}
	}

	private static Parameter parameter(ModuleDefinition definition, String id) {
		return definition.getParameters().stream()
			.filter(p -> (P + id).equals(p.getExtId())).findFirst().orElseThrow();
	}

	private static void set(TLObject device, String id, int value) {
		DeviceConfiguration configuration = new DeviceConfiguration(device);
		ParameterView view = null;
		for (Object item : configuration.getShownItems().keySet()) {
			if (item instanceof ParameterView candidate && id.equals(ModuleParts.partId(candidate))) {
				view = candidate;
			}
		}
		assertNotNull("Not shown: " + id, view);
		try (Transaction tx = kb().beginTransaction()) {
			DeviceSettings.setValue(device, view, Integer.valueOf(value));
			tx.commit();
		}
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
		return KBSetup.getSingleKBTest(ServiceTestSetup.createSetup(TestModuleBaseValue.class,
			ModelService.Module.INSTANCE, LabelProviderService.Module.INSTANCE, PersonManager.Module.INSTANCE));
	}

}
