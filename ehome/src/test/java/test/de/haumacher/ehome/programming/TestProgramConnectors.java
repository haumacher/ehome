/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package test.de.haumacher.ehome.programming;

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

import com.top_logic.basic.util.ResKey;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.wrap.person.PersonManager;
import com.top_logic.layout.provider.LabelProviderService;
import com.top_logic.model.TLObject;
import com.top_logic.util.model.ModelService;

import de.haumacher.ehome.model.catalog.ProgramAssignment;
import de.haumacher.ehome.model.operational.Interface;
import de.haumacher.ehome.model.operational.Program;
import de.haumacher.ehome.model.physical.Connection;
import de.haumacher.ehome.model.physical.Connector;
import de.haumacher.ehome.model.physical.Device;
import de.haumacher.ehome.modules.ModuleParts;
import de.haumacher.ehome.programming.DeviceChanges;
import de.haumacher.ehome.programming.DeviceConfiguration;
import de.haumacher.ehome.programming.DownloadImage;
import de.haumacher.ehome.programming.GroupAddressConnections;
import de.haumacher.ehome.programming.I18NConstants;
import de.haumacher.ehome.programming.ProgramChanges;

/**
 * The connectors of a device whose program changes (haumacher/ehome #241), on the MDT AKK-0416.03 of the KNX test
 * system: <code>samples/KNX-Testsystem.knxproj</code> gives it the program <code>…-21-83B5</code>, the ETS 6 export
 * of the same system brings the program <code>…-21-266B</code> of the product into the catalog. Changed to the other
 * program and back, the device keeps one connector per object with its group addresses and has no problem; a
 * connector of an object of another program is reported as such, not as switched off by the parameters.
 */
@SuppressWarnings("javadoc")
public class TestProgramConnectors extends BasicTestCase {

	private static final String OWN = "M-0083_A-000C-21-83B5";

	private static final String OTHER = "M-0083_A-000C-21-266B";

	public void testProgramChange() throws Exception {
		List<TLObject> before = instances("ehome.project:Project");
		importSample("samples/KNX-Testsystem.knxproj");
		importSample("samples/KNX-Testsystem-ETS6.knxproj");
		List<TLObject> projects = SharedData.newProjects(before);
		try {
			TLObject project = projects.stream()
				.filter(p -> actuator(p) != null && program(actuator(p)).getExtId().equals(OWN)).findFirst().orElseThrow();
			Device device = (Device) actuator(project);
			Map<Integer, List<String>> connections = connections(device);
			assertEquals(List.of("0/0/34"), connections.get(0));
			assertEquals(List.of("0/0/37"), connections.get(7));
			assertEquals(List.of(), GroupAddressConnections.deviceProblems(device));

			// To the other program: every connector whose number has an object in effect there goes over to it, the
			// others (the device's values are those of the old program, the new one runs with its defaults) stay
			// and are reported as objects of another program. No group address is lost.
			setProgram(device, OTHER);
			assertEquals(OTHER, program(device).getExtId());
			assertEquals(connections, connections(device));
			java.util.Set<Integer> inEffect = new java.util.HashSet<>();
			for (Interface placed : new DeviceConfiguration(device).getActiveInterfaces().values()) {
				inEffect.add(placed.getPort().getIndex());
			}
			int left = 0;
			for (Connector connector : device.getConnectors()) {
				Interface placed = ModuleParts.port(connector);
				boolean own = OTHER.equals(ModuleParts.programOf(placed).getExtId());
				assertEquals(placed.getExtId(), inEffect.contains(placed.getPort().getIndex()), own);
				if (!own) {
					left++;
				}
			}
			assertTrue("Objects 0 and 7 are in effect in both programs.", inEffect.containsAll(List.of(0, 7)));
			List<ResKey> reported = GroupAddressConnections.deviceProblems(device);
			assertEquals(left, reported.size());
			for (ResKey problem : reported) {
				assertEquals(I18NConstants.WARNING_OBJECT_OTHER_PROGRAM__OBJECT_PROGRAM_ADDRESSES.getKey(), problem.getKey());
			}

			// And back.
			setProgram(device, OWN);
			assertOwnProgram(device);
			assertEquals(connections, connections(device));
			assertEquals(List.of(), GroupAddressConnections.deviceProblems(device));

			// A connector left on an object of another program (data of before haumacher/ehome #241) says so.
			Interface foreign = placement(project, OTHER, 0);
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				Connector stale = de.haumacher.ehome.model.physical.EhomePhysicalFactory.getInstance().createConnector();
				ModuleParts.bind(stale, ModuleParts.PORT, foreign);
				stale.setActive(true);
				device.addConnector(stale);
				Connection connection = de.haumacher.ehome.model.physical.EhomePhysicalFactory.getInstance().createConnection();
				connection.setKind(de.haumacher.ehome.model.physical.ConnectionType.receiveClassifier());
				connection.setTarget(device.getConnectors().stream().flatMap(c -> c.getConnections().stream())
					.findFirst().orElseThrow().getTarget());
				stale.addConnection(connection);
				tx.commit();
			}
			List<ResKey> problems = GroupAddressConnections.deviceProblems(device);
			assertEquals(1, problems.size());
			assertEquals(I18NConstants.WARNING_OBJECT_OTHER_PROGRAM__OBJECT_PROGRAM_ADDRESSES.getKey(),
				problems.get(0).getKey());
		} finally {
			SharedData.deleteProjects(projects);
		}
	}

	private static TLObject actuator(TLObject project) {
		for (TLObject device : DeviceChanges.devices(project)) {
			if ("1.3.5".equals(DownloadImage.individualAddressText(device))) {
				return device;
			}
		}
		return null;
	}

	private static Program program(TLObject device) {
		return DeviceConfiguration.program(device);
	}

	private static void setProgram(Device device, String id) {
		ProgramAssignment assignment = device.getType().getProduct().getPrograms().stream()
			.filter(a -> a.getProgram() != null && id.equals(a.getProgram().getExtId())).findFirst().orElseThrow();
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			device.setProgram(assignment);
			tx.commit();
		}
	}

	/** Every connector of the device is on an object of its program. */
	private static void assertOwnProgram(Device device) {
		Program program = program(device);
		for (Connector connector : device.getConnectors()) {
			assertEquals(ModuleParts.port(connector).getExtId(), program, ModuleParts.programOf(ModuleParts.port(connector)));
		}
	}

	/** The group addresses of the device's objects by their numbers, each object once. */
	private static Map<Integer, List<String>> connections(Device device) {
		Map<Integer, List<String>> result = new TreeMap<>();
		for (Connector connector : device.getConnectors()) {
			Integer number = ModuleParts.port(connector).getPort().getIndex();
			assertFalse("Two connectors of object " + number, result.containsKey(number));
			List<String> addresses = new ArrayList<>();
			for (Connection connection : connector.getConnections()) {
				addresses.add(String.valueOf(connection.getTarget().getAddress()));
			}
			addresses.sort(null);
			result.put(number, addresses);
		}
		return result;
	}

	private static Interface placement(TLObject project, String programId, int number) {
		for (TLObject device : DeviceChanges.devices(project)) {
			for (Interface placed : new DeviceConfiguration(device).getActiveInterfaces().values()) {
				if (placed.getPort().getIndex() == number && programId.equals(ModuleParts.programOf(placed).getExtId())) {
					return placed;
				}
			}
		}
		// The other project holds the device of that program.
		for (TLObject other : instances("ehome.project:Project")) {
			if (other == project) {
				continue;
			}
			for (TLObject device : DeviceChanges.devices(other)) {
				for (Interface placed : new DeviceConfiguration(device).getActiveInterfaces().values()) {
					if (placed.getPort().getIndex() == number
						&& programId.equals(ModuleParts.programOf(placed).getExtId())) {
						return placed;
					}
				}
			}
		}
		throw new AssertionError("No object " + number + " of " + programId);
	}

	public static Test suite() {
		return KBSetup.getSingleKBTest(ServiceTestSetup.createSetup(TestProgramConnectors.class,
			ModelService.Module.INSTANCE, LabelProviderService.Module.INSTANCE, PersonManager.Module.INSTANCE,
			ProgramChanges.Module.INSTANCE));
	}

}
