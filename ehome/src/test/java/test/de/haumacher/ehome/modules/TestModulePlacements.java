/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package test.de.haumacher.ehome.modules;

import static test.de.haumacher.ehome.importer.TestEtsImport.importSample;
import static test.de.haumacher.ehome.importer.TestEtsImport.instances;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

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
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.util.model.ModelService;

import de.haumacher.ehome.model.catalog.ProgramAssignment;
import de.haumacher.ehome.model.operational.EnumerationType;
import de.haumacher.ehome.model.operational.EnumerationValue;
import de.haumacher.ehome.model.operational.Interface;
import de.haumacher.ehome.model.operational.ParameterView;
import de.haumacher.ehome.model.operational.Program;
import de.haumacher.ehome.model.physical.Device;
import de.haumacher.ehome.modules.InstanceInfo;
import de.haumacher.ehome.modules.ModuleParts;
import de.haumacher.ehome.programming.DeviceConfiguration;
import de.haumacher.ehome.programming.DeviceSettings;
import de.haumacher.ehome.programming.DeviceTexts;
import de.haumacher.ehome.programming.DownloadImage;
import de.haumacher.ehome.programming.download.DownloadPlan;
import de.haumacher.ehome.programming.download.DownloadPlanner;

/**
 * Fixed placements of dynamic modules (haumacher/ehome #119): the artificial product file
 * <code>src/test/fixtures/TestModulePlacements.knxprod</code> (made by
 * <code>src/test/fixtures/make-fixtures.py</code>) and its program <code>M-0083_A-FF74-01-0000</code>,
 * the memory layout and load procedure of the test system's actuator with three module definitions
 * (switching <code>MD-1</code>, staircase <code>MD-2</code> and pulse mode <code>MD-3</code>) and 12
 * placements: one of each in a switch on the mode of each of the channels A to D, with the arguments
 * ParamOffsBase 20, 90, 160, 230 (numeric, offsets by <code>BaseOffset</code>), ObjNumberBase 1, 11,
 * 21, 31 (numeric, object numbers by <code>BaseNumber</code>) and ChNo A to D (text, in the texts as
 * <code>{{ChNo}}</code>).
 *
 * <p>
 * The test system's actuator 1.3.5 (<code>samples/KNX-Testsystem.knxproj</code>) is the hardware
 * <code>M-0083_H-3.2E13-2</code>, to which the product file assigns that program: the device is
 * switched to it, configured and connected, and its full download is planned with the instances'
 * object numbers and offsets.
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestModulePlacements extends BasicTestCase {

	private static final String FILE = "src/test/fixtures/TestModulePlacements.knxprod";

	private static final String PROGRAM = "M-0083_A-FF74-01-0000";

	private static final String P = PROGRAM + "_";

	private static final String ASSIGNMENT = "M-0083_H-3.2E13-2_HP-FF74-01-0000";

	/** The segment of the parameters (AS-44EC at 0x44EC). */
	private static final int PARAMETERS = 17644;

	public void testSwitchActuator() throws Exception {
		// The samples' master data first, which the database's programs refer to.
		List<TLObject> before = instances("ehome.project:Project");
		importSample("samples/KNX-Testsystem.knxproj");
		assertEquals(List.of(), ModuleFixtures.importProduct(FILE));
		Program program = program();
		assertFalse(program.getUsesModules());
		assertEquals(3, program.getModules().size());

		try {
			TLObject device = actuator(SharedData.newProjects(before));
			// The test system's actuator runs the program without modules of its own database.
			assertFalse(PROGRAM.equals(DeviceConfiguration.program(device).getExtId()));
			try (Transaction tx = kb().beginTransaction()) {
				// Switched to the test program for its hardware (in the app: the field "Program" of the
				// device's form).
				((Device) device).setProgram(assignment());
				tx.commit();
			}
			assertSame(program, DeviceConfiguration.program(device));
			checkChannels(device);
		} finally {
			SharedData.deleteProjects(SharedData.newProjects(before));
		}
	}

	private void checkChannels(TLObject device) {
		DeviceConfiguration configuration = new DeviceConfiguration(device);
		// The channels in switching mode by default: one instance of the switching module each.
		List<String> ids = configuration.getInstances().stream().map(InstanceInfo::getId).toList();
		assertEquals(List.of("MD-1_M-1_MI-1", "MD-1_M-4_MI-1", "MD-1_M-7_MI-1", "MD-1_M-10_MI-1"),
			ids.stream().sorted(Comparator.comparing(id -> Integer.valueOf(id.split("_")[1].substring(2)))).toList());
		// Without its old connectors: the objects of the old program are not part of the download.
		assertTrue(configuration.getConnectors().isEmpty());

		// Channel B: "Switch" is object 0 + 11, "Status" 4 + 11; "Contact" at offset 4 + 90.
		Interface switchB = object(configuration, P + "MD-1_M-4_MI-1_O-2-0_R-");
		Interface statusB = object(configuration, P + "MD-1_M-4_MI-1_O-2-4_R-");
		assertEquals(11, switchB.getPort().getIndex());
		assertEquals(15, statusB.getPort().getIndex());
		ParameterView contactB = view(configuration, P + "MD-1_M-4_MI-1_P-1_R-");
		ParameterView contactA = view(configuration, P + "MD-1_M-1_MI-1_P-1_R-");
		assertEquals(90 + 4, configuration.parameter(contactB).getAddress().getByteOffset());
		assertEquals(20 + 4, configuration.parameter(contactA).getAddress().getByteOffset());

		// The texts of the editor: no placeholder left, the channel titled by its text parameter (empty:
		// left out), the block by its default ({{0:...}}).
		List<String> texts = new ArrayList<>();
		collectTexts(device, configuration, device, texts);
		assertFalse(texts.toString(), texts.isEmpty());
		assertTrue(texts.toString(), texts.stream().noneMatch(t -> t.contains("{{")));
		assertTrue(texts.toString(), texts.contains("Kanal B: Kontakt"));
		assertTrue(texts.toString(), texts.contains("Kanal B: Schalten"));

		DownloadImage defaults = plan(device).getImage();
		List<TLObject> addresses = DeviceSettings.groupAddresses(device);
		try (Transaction tx = kb().beginTransaction()) {
			DeviceSettings.connect(device, switchB, addresses.get(0), kind("send"));
			DeviceSettings.connect(device, statusB, addresses.get(1), kind("send"));
			Object normallyClosed = otherChoice(contactB, configuration.value(contactB));
			DeviceSettings.setValue(device, contactB, normallyClosed);
			tx.commit();
		}
		DownloadPlan plan = plan(device);
		DownloadImage image = plan.getImage();
		assertEquals(List.of(11, 15), associatedObjects(image));
		// The value of channel B in its byte, channel A's unchanged.
		assertFalse(defaults.byteAt(PARAMETERS + 94).equals(image.byteAt(PARAMETERS + 94)));
		assertEquals(defaults.byteAt(PARAMETERS + 24), image.byteAt(PARAMETERS + 24));
	}

	private static void collectTexts(TLObject device, DeviceConfiguration configuration, Object page,
			List<String> texts) {
		for (Object item : configuration.getItems(page)) {
			texts.add(DeviceTexts.label(device, item));
		}
		for (Object inner : configuration.getPages(page)) {
			texts.add(DeviceTexts.label(device, inner));
			collectTexts(device, configuration, inner, texts);
		}
	}

	private static Object otherChoice(ParameterView view, String current) {
		EnumerationType type = (EnumerationType) view.getParameter().getType();
		for (EnumerationValue entry : type.getValues()) {
			Object value = entry.getValue();
			if (!String.valueOf(value).equals(current)) {
				return value;
			}
		}
		fail("No other value of " + view);
		return null;
	}

	private static DownloadPlan plan(TLObject device) {
		DownloadPlan plan = DownloadPlanner.plan(device, DownloadPlan.Kind.FULL);
		assertTrue(plan.getProblems().toString(), plan.isExecutable());
		return plan;
	}

	private static Interface object(DeviceConfiguration configuration, String idStart) {
		for (Interface placed : configuration.getActiveInterfaces().values()) {
			if (ModuleParts.partId(placed).startsWith(idStart)) {
				return placed;
			}
		}
		fail("No object " + idStart);
		return null;
	}

	private static ParameterView view(DeviceConfiguration configuration, String idStart) {
		for (Object item : configuration.getShownItems().keySet()) {
			if (item instanceof ParameterView view && ModuleParts.partId(view).startsWith(idStart)) {
				return view;
			}
		}
		fail("No parameter " + idStart);
		return null;
	}

	/**
	 * The numbers of the objects in the association table of the image (the number of entries, then
	 * per entry the index of the address and the number of the object).
	 */
	private static List<Integer> associatedObjects(DownloadImage image) {
		byte[] data = image.getAssociationTable().data();
		List<Integer> result = new ArrayList<>();
		for (int n = 0, cnt = data[0] & 0xFF; n < cnt; n++) {
			result.add(Integer.valueOf(data[2 + 2 * n] & 0xFF));
		}
		return result;
	}

	private static TLObject actuator(List<TLObject> projects) {
		for (TLObject device : SharedData.within("ehome.physical:Device", projects)) {
			Integer address = DownloadImage.individualAddress(device);
			if (address != null && address.intValue() == (1 << 12 | 3 << 8 | 5)) {
				return device;
			}
		}
		fail("No device 1.3.5.");
		return null;
	}

	private static ProgramAssignment assignment() {
		return instances("ehome.catalog:ProgramAssignment").stream()
			.map(ProgramAssignment.class::cast)
			.filter(a -> ASSIGNMENT.equals(a.getExtId())).findFirst().orElseThrow();
	}

	private static Program program() {
		return (Program) instances("ehome.operational:Program").stream()
			.filter(p -> PROGRAM.equals(((Program) p).getExtId())).findFirst().orElseThrow();
	}

	private static TLObject kind(String name) {
		return (TLObject) TLModelUtil.findPart("ehome.physical:ConnectionType#" + name);
	}

	private static KnowledgeBase kb() {
		return PersistencyLayer.getKnowledgeBase();
	}

	public static Test suite() {
		return KBSetup.getSingleKBTest(ServiceTestSetup.createSetup(TestModulePlacements.class,
			ModelService.Module.INSTANCE, LabelProviderService.Module.INSTANCE, PersonManager.Module.INSTANCE));
	}

}
