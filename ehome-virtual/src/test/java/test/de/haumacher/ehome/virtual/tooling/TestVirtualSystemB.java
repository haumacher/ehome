/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package test.de.haumacher.ehome.virtual.tooling;

import static test.de.haumacher.ehome.virtual.tooling.VirtualTesting.gateway;
import static test.de.haumacher.ehome.virtual.tooling.VirtualTesting.loopback;
import static test.de.haumacher.ehome.virtual.tooling.VirtualTesting.manager;
import static test.de.haumacher.ehome.virtual.tooling.VirtualTesting.read;
import static test.de.haumacher.ehome.virtual.tooling.VirtualTesting.writing;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;
import test.com.top_logic.basic.module.ServiceTestSetup;
import test.com.top_logic.knowledge.KBSetup;

import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.wrap.person.PersonManager;
import com.top_logic.layout.provider.LabelProviderService;
import com.top_logic.model.TLObject;
import com.top_logic.util.model.ModelService;

import de.haumacher.ehome.knx.GA;
import de.haumacher.ehome.knx.ParameterValues;
import de.haumacher.ehome.model.operational.Interface;
import de.haumacher.ehome.model.operational.Parameter;
import de.haumacher.ehome.model.operational.ParameterView;
import de.haumacher.ehome.model.operational.Program;
import de.haumacher.ehome.model.physical.Connection;
import de.haumacher.ehome.model.physical.Connector;
import de.haumacher.ehome.model.physical.Device;
import de.haumacher.ehome.programming.DeviceConfiguration;
import de.haumacher.ehome.programming.DeviceSettings;
import de.haumacher.ehome.programming.download.CalimeroReader;
import de.haumacher.ehome.programming.download.CalimeroWriter;
import de.haumacher.ehome.programming.download.DeviceComparison;
import de.haumacher.ehome.programming.download.DownloadExecutor;
import de.haumacher.ehome.programming.download.DownloadPlan;
import de.haumacher.ehome.programming.download.DownloadPlanner;
import de.haumacher.ehome.programming.download.LoadControls;
import de.haumacher.ehome.programming.download.Operation;
import de.haumacher.ehome.programming.download.ReadOut;
import de.haumacher.ehome.programming.download.Snapshot;
import de.haumacher.ehome.scan.ReadBack;
import de.haumacher.ehome.virtual.server.Endpoint;
import de.haumacher.ehome.virtual.tooling.VirtualInterfaceManager;
import de.haumacher.ehome.virtual.tooling.device.MappedLoadStateRule;
import de.haumacher.ehome.virtual.tooling.device.ProjectDevices;
import de.haumacher.ehome.virtual.tooling.device.SimulatedDevice;
import de.haumacher.ehome.virtual.tooling.server.TransportTiming;
import de.haumacher.ehome.virtual.tooling.server.VirtualInterface;
import de.haumacher.ehome.virtual.tooling.trace.TraceOperations;

/**
 * E-Home's download into the virtual device in its System B mode (mask 07B0, relative segments, haumacher/ehome
 * #236), over KNXnet/IP tunnelling on the loopback address: the device 1.0.1 of the app's fixture
 * <code>TestSystemB.knxproj</code> (see <code>make-fixtures.py</code>), its delay set to 500 first.
 *
 * <p>
 * The device places each relative segment the download allocates and names its start in property 7; the trace it
 * records is the download plan operation by operation, its relative accesses at those starts. Afterwards its memory
 * holds the image there (the byte of the parameter segment outside the image filled with FF), its load states are
 * loaded, its program version the program's, its download stamps those of its segments. The read-out compares
 * identical offline; the device's configuration taken over from the bus into the same device emptied before gives
 * the connections and parameter values it was downloaded with.
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestVirtualSystemB extends BasicTestCase {

	private static final String DELAY = "M-0008_A-FF92-01-0000_P-2_R-1";

	public void testSystemB() throws Exception {
		TLObject project = TestVirtualDownload.importProject("../ehome/src/test/fixtures/TestSystemB.knxproj");
		try {
			TLObject device = TestVirtualDownload.device(project, 0x1001);
			set(device, view(device, DELAY), 500);
			check(device);
		} finally {
			TestVirtualDownload.delete(project);
		}
	}

	private static void check(TLObject device) throws Exception {
		Program program = DeviceConfiguration.program(device);
		assertEquals(0x07B0, program.getMask().getNumber());
		DownloadPlan plan = DownloadPlanner.plan(device, DownloadPlan.Kind.FULL);
		assertEquals(plan.dump(), List.of(), plan.getProblems());
		SimulatedDevice simulated = ProjectDevices.create(device, MappedLoadStateRule.ECHO);
		assertTrue(simulated.systemB());
		assertNotNull("System B has the PEI program object.", simulated.property(5, SimulatedDevice.PID_OBJECT_TYPE, 1, 1));

		Endpoint endpoint = loopback();
		VirtualInterfaceManager manager = manager("download-system-b");
		VirtualInterface running = manager.start(simulated, endpoint, TransportTiming.DEFAULT, Map.of("plan", "system-b"));
		File file = running.recorder().file();
		try {
			writing(() -> {
				try (CalimeroWriter writer = CalimeroWriter.open(gateway(endpoint), plan.getIndividualAddress())) {
					DownloadExecutor.Result result = new DownloadExecutor(ms -> {
						// The delays of the procedure need no real time here.
					}).execute(plan, writer, (number, count, operation) -> {
						// No progress.
					});
					assertTrue(result.failure(), result.success());
				}
			});
			VirtualTesting.awaitConnectionEnded(running);
		} finally {
			manager.stop();
		}

		// The trace is the plan, the relative accesses at the starts the device chose.
		Map<Integer, Integer> starts = new TreeMap<>();
		for (int lsm = 1; lsm <= 4; lsm++) {
			assertNotNull("segment " + lsm, simulated.segmentStart(lsm));
			starts.put(lsm, simulated.segmentStart(lsm));
		}
		List<Operation> recorded = TraceOperations.operations(read(file).entries());
		assertEquals("the trace differs from the plan\n" + plan.dump(), List.of(),
			TraceOperations.compare(plan.getOperations(), recorded, starts));

		// The memory at the starts as the plan writes it; the byte 12 of the parameters filled by the allocation.
		byte[] memory = simulated.memorySnapshot();
		for (Operation operation : plan.getOperations()) {
			if (operation instanceof Operation.WriteRelativeMemory write) {
				int address = starts.get(write.stateMachine()) + write.offset();
				assertEquals(String.format("memory %04X", address), HexFormat.of().formatHex(write.data()),
					HexFormat.of().formatHex(Arrays.copyOfRange(memory, address, address + write.data().length)));
			}
		}
		assertEquals("0101 01f4 1122 3344 5566 7788 ffaa bb01".replace(" ", ""),
			HexFormat.of().formatHex(Arrays.copyOfRange(memory, starts.get(4), starts.get(4) + 16)));
		assertEquals("00040901090209030904",
			HexFormat.of().formatHex(Arrays.copyOfRange(memory, starts.get(1), starts.get(1) + 10)));
		for (int lsm = 1; lsm <= 5; lsm++) {
			assertEquals("load state " + lsm, LoadControls.STATE_LOADED, simulated.state(lsm));
		}
		assertEquals(HexFormat.of().formatHex(DownloadPlanner.applicationId(program)),
			HexFormat.of().formatHex(simulated.property(4, LoadControls.PID_PROGRAM_VERSION, 1, 1)));
		for (int lsm = 1; lsm <= 4; lsm++) {
			int start = starts.get(lsm);
			assertEquals("stamp " + lsm,
				HexFormat.of().formatHex(LoadControls.stamp(0xFF,
					Arrays.copyOfRange(memory, start, start + simulated.segmentSize(lsm)))),
				HexFormat.of().formatHex(simulated.property(lsm, 27, 1, 1)));
		}

		// The read-out compares identical offline.
		manager.start(simulated, endpoint, Map.of("readout", "system-b"));
		Snapshot snapshot;
		try (CalimeroReader reader = CalimeroReader.open(gateway(endpoint), plan.getIndividualAddress())) {
			snapshot = ReadOut.read(device, reader, (number, count, block) -> {
				// No progress.
			});
		} finally {
			manager.stop();
		}
		assertTrue(snapshot.isComplete());
		assertEquals(starts.get(1), snapshot.getAddressTable());
		DeviceComparison.Result comparison = DeviceComparison.compare(program, plan, snapshot);
		assertEquals(4, comparison.blocks().size());
		assertEquals(comparison.blocks().toString(), 4, comparison.identicalBlocks());

		// The take-over from the bus into the device emptied before gives what was downloaded.
		TreeSet<String> connections = connections(device);
		Map<String, String> values = values(device);
		assertEquals(4, connections.size());
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			DeviceSettings.removeSettings(device, new ArrayList<>(((Device) device).getSettings()));
			for (TLObject connector : new DeviceConfiguration(device).getConnectors()) {
				for (Connection connection : new ArrayList<>(((Connector) connector).getConnections())) {
					DeviceSettings.disconnect(connection);
				}
			}
			tx.commit();
		}
		assertTrue(connections(device).isEmpty());
		assertFalse(values.equals(values(device)));
		manager.start(simulated, endpoint, Map.of("readback", "system-b"));
		ReadBack.Memory read;
		try (CalimeroReader reader = CalimeroReader.open(gateway(endpoint), plan.getIndividualAddress())) {
			read = ReadBack.read(device, reader, (done, total, what) -> {
				// No progress.
			});
		} finally {
			manager.stop();
		}
		ReadBack.Report report = ReadBack.takeOver(device, read);
		assertTrue(report.problems() + " " + report.differences(), report.identical());
		assertEquals(connections, connections(device));
		assertEquals(values, values(device));
	}

	private static TreeSet<String> connections(TLObject device) {
		TreeSet<String> result = new TreeSet<>();
		for (TLObject connector : new DeviceConfiguration(device).getConnectors()) {
			Interface placed = ((Connector) connector).getPort();
			for (Connection connection : ((Connector) connector).getConnections()) {
				GA ga = connection.getTarget().getAddress();
				result.add(placed.getPort().getIndex() + " " + ga.getValue() + " " + connection.getKind().getName());
			}
		}
		return result;
	}

	private static Map<String, String> values(TLObject device) {
		DeviceConfiguration configuration = new DeviceConfiguration(device);
		Map<String, String> result = new TreeMap<>();
		for (ParameterView view : configuration.getActiveViews().values()) {
			result.put(view.getParameter().getExtId(), ParameterValues.encode(configuration.valueHolder(view)));
		}
		return result;
	}

	private static ParameterView view(TLObject device, String id) {
		for (Parameter parameter : DeviceConfiguration.program(device).getParameters()) {
			for (ParameterView view : parameter.getViews()) {
				if (id.equals(view.getExtId())) {
					return view;
				}
			}
		}
		throw new AssertionError("No parameter reference " + id);
	}

	private static void set(TLObject device, ParameterView view, int value) {
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			DeviceSettings.setValue(device, view, Long.valueOf(value));
			tx.commit();
		}
	}

	public static Test suite() {
		return KBSetup.getSingleKBTest(ServiceTestSetup.createSetup(TestVirtualSystemB.class,
			ModelService.Module.INSTANCE, LabelProviderService.Module.INSTANCE, PersonManager.Module.INSTANCE));
	}

}
