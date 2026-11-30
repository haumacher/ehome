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
 * A parameter of a module definition whose value is based on an argument (ETS: <code>Parameter@BaseValue</code>):
 * the product database of the Theben MIX 2 actuators (<code>src/test/fixtures/Theben_MIX2_V21.knxprod</code>,
 * the public database of Theben), program <code>M-0048_A-493B-21-B471</code>.
 *
 * <p>
 * The channel module of the RMG 8 S (<code>MD-1</code>, argument <code>ChannelNr</code> from the
 * allocator <code>L-3</code>, Start 1) has the read-only parameter "MIRROR_ChannelNr"
 * (<code>MD-1_P-79</code>, <code>Value="0" BaseValue="..._MD-1_A-3"</code>): its value in an instance
 * is the channel's number, and the module's parameter "Hauptparameter von C1 kopieren"
 * (<code>MD-1_P-80_R-89</code>, hidden) is in effect only where it is greater than 1. Before, the import refused the
 * program's modules for this construct.
 * </p>
 *
 * <p>
 * The test takes about 6 s, above the budget of 5 s, for the import of the database (one program of
 * 7.7 MB of XML, most of it translations): its modules are placed in the switches of the program's
 * dynamic part by the kind of the base module, which the reduction to the module structure
 * (<code>ModuleStructure</code>) leaves out.
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestThebenMix2Modules extends BasicTestCase {

	private static final String DATABASE = "src/test/fixtures/Theben_MIX2_V21.knxprod";

	private static final String PROGRAM = "M-0048_A-493B-21-B471";

	private static final String P = PROGRAM + "_";

	private static final String ASSIGNMENT = "M-0048_H-4930220-2_HP-493B-21-B471";

	public void testChannelNumber() throws Exception {
		List<TLObject> before = instances("ehome.project:Project");
		// The samples' master data first, which the database's program refers to.
		importSample("samples/Test.knxproj");
		assertEquals(List.of(), ProductDatabases.importWithoutMasterData(DATABASE));
		Program program = program();
		assertFalse(program.getUsesModules());
		ModuleDefinition channel = program.getModules().stream()
			.filter(m -> (P + "MD-1").equals(m.getExtId())).findFirst().orElseThrow();
		Parameter mirror = channel.getParameters().stream()
			.filter(p -> (P + "MD-1_P-79").equals(p.getExtId())).findFirst().orElseThrow();
		assertSame(channel.getArguments().stream().filter(a -> "ChannelNr".equals(a.getName())).findFirst()
			.orElseThrow(), mirror.getBase());

		try {
			TLObject line = SharedData.within("ehome.physical:Line", SharedData.newProjects(before)).get(0);
			TLObject device;
			try (Transaction tx = kb().beginTransaction()) {
				TLObject assignment = assignment();
				TLObject variant = ((Product) assignment.tContainer()).getVariants().iterator().next();
				device = DevicePlanning.create(line, variant, assignment, Integer.valueOf(20), "TEST RMG 8 S", null);
				tx.commit();
			}
			// The kind of the base module: RMG 8 S.
			set(device, P + "P-57_R-57", 1);

			DeviceConfiguration configuration = new DeviceConfiguration(device);
			assertEquals(List.of(), configuration.getModuleProblems());
			Map<String, String> channels = new TreeMap<>();
			List<String> copies = new ArrayList<>();
			for (InstanceInfo instance : configuration.getInstances()) {
				if (instance.getDefinition() != channel) {
					continue;
				}
				ParameterView view = (ParameterView) ModuleParts.wrap(mirror.getViews().iterator().next(), instance);
				channels.put(instance.getValues().get(mirror.getBase()), configuration.value(view));
			}
			for (ParameterView view : configuration.getActiveViews().values()) {
				if (ModuleParts.partId(view).matches(".*_MD-1_.*_P-80_R-89")) {
					copies.add(ModuleParts.instance(view).getValues().get(mirror.getBase()));
				}
			}
			// Eight channels, the value of the mirror the channel number.
			assertEquals(Map.of("1", "1", "2", "2", "3", "3", "4", "4", "5", "5", "6", "6", "7", "7", "8", "8"),
				channels);
			// "Copy from C1" in effect in every channel but C1.
			assertEquals(List.of("2", "3", "4", "5", "6", "7", "8"), copies.stream().sorted().toList());
		} finally {
			SharedData.deleteProjects(SharedData.newProjects(before));
		}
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
		return KBSetup.getSingleKBTest(ServiceTestSetup.createSetup(TestThebenMix2Modules.class,
			ModelService.Module.INSTANCE, LabelProviderService.Module.INSTANCE, PersonManager.Module.INSTANCE));
	}

}
