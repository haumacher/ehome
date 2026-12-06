/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package test.de.haumacher.ehome.connection;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import junit.framework.Test;
import test.com.top_logic.basic.BasicTestCase;
import test.com.top_logic.basic.module.ServiceTestSetup;
import test.com.top_logic.knowledge.KBSetup;
import test.de.haumacher.ehome.importer.SharedData;

import com.top_logic.knowledge.wrap.person.PersonManager;
import com.top_logic.layout.provider.LabelProviderService;
import com.top_logic.model.TLObject;
import com.top_logic.util.model.ModelService;

import de.haumacher.ehome.connection.ControllerConnections;
import de.haumacher.ehome.programming.download.BusPath;
import de.haumacher.ehome.programming.download.CalimeroWriter;
import de.haumacher.ehome.settings.OperatorSettings;

/**
 * The round trips a download makes through the bus session of a controller far from E-Home
 * (haumacher/ehome #246): a verified memory write (the write, the read back) costs one round trip for
 * each data unit that needs an answer, two in all; E-Home's acknowledgement of the device's answer
 * goes on the way without a round trip of its own, in front of the next write.
 *
 * <p>
 * The controller is a {@link FakeBusController} with a latency: each message of E-Home is handled
 * that long after it was sent, messages on the way overlap. Before #246 every acknowledgement waited
 * for its outcome, three round trips per verified write.
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestBusSessionRoundTrips extends BasicTestCase {

	/** The device 1.3.5. */
	private static final int DEVICE = 0x1305;

	/** The round trip between E-Home and the controller, in milliseconds. */
	private static final long LATENCY = 100;

	/** The transport control of a numbered data unit (the upper bits of the TPCI). */
	private static final int DATA = 0x40;

	/** The transport control of an acknowledgement (without its sequence number). */
	private static final int ACK = 0xC2;

	/** The verified writes measured. */
	private static final int WRITES = 6;

	private TLObject _project;

	private FakeBusController _fake;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_project = ControllerEndpoint.project("Bus session round trips");
		_fake = FakeBusController.connect(_project, "homecontrol-far", true);
	}

	@Override
	protected void tearDown() throws Exception {
		_fake.stop();
		ControllerConnections.awaitKnowledgeBase();
		SharedData.deleteProjects(List.of(_project));
		super.tearDown();
	}

	/**
	 * Verified writes of a standard frame each: two round trips per write, the acknowledgement of the
	 * read's answer sent before the next write without waiting.
	 */
	public void testVerifiedWrites() throws Exception {
		MemoryDevice device = new MemoryDevice(DEVICE, new byte[] { 0x07, 0x05 });
		_fake.setBus(device);
		_fake.setLatency(LATENCY);
		BusPath path = new BusPath.Controller("homecontrol-far", _fake.connection());
		OperatorSettings.Config config = OperatorSettings.config();
		boolean before = config.getProgrammingWriteEnabled();
		config.setProgrammingWriteEnabled(true);
		try (CalimeroWriter writer = CalimeroWriter.open(path, DEVICE)) {
			// The connection is open before the measurement.
			writer.readMemory(0x4000, 1);
			int sentBefore = _fake.framesSent().size();
			long start = System.nanoTime();
			for (int n = 0; n < WRITES; n++) {
				int address = 0x4100 + n * 12;
				byte[] data = new byte[12];
				Arrays.fill(data, (byte) (n + 1));
				writer.writeMemory(address, data);
				assertEquals(List.of(), diff(data, writer.readMemory(address, data.length)));
			}
			long elapsed = (System.nanoTime() - start) / 1_000_000;
			int roundTrips = Math.round((float) elapsed / LATENCY);
			assertTrue("two round trips per verified write, not three: " + elapsed + " ms for " + WRITES
				+ " writes at " + LATENCY + " ms", elapsed < WRITES * LATENCY * 5 / 2);
			assertTrue("each data unit waits for its round trip: " + roundTrips, roundTrips >= 2 * WRITES);

			// Per write: the write, the read, the acknowledgement of the read's answer, in this order.
			List<Integer> tpci = tpci(_fake.framesSent().subList(sentBefore, _fake.framesSent().size()));
			assertEquals(3 * WRITES, tpci.size());
			for (int n = 0; n < WRITES; n++) {
				assertEquals(String.valueOf(tpci), DATA, tpci.get(3 * n).intValue() & 0xC0);
				assertEquals(String.valueOf(tpci), DATA, tpci.get(3 * n + 1).intValue() & 0xC0);
				assertEquals(String.valueOf(tpci), ACK, tpci.get(3 * n + 2).intValue() & 0xC3);
			}
			assertEquals(WRITES, device.memoryWrites());
			byte[] last = new byte[12];
			Arrays.fill(last, (byte) WRITES);
			assertEquals(List.of(), diff(last, device.memory(0x4100 + (WRITES - 1) * 12, 12)));
		} finally {
			config.setProgrammingWriteEnabled(before);
		}
	}

	/**
	 * The transport control of each cEMI L_Data frame: after the message code, the additional
	 * information with its length, the two control fields, the addresses and the length.
	 */
	private static List<Integer> tpci(List<String> frames) {
		List<Integer> result = new ArrayList<>();
		for (String frame : frames) {
			byte[] bytes = TestBusSessionLink.hex(frame);
			result.add(Integer.valueOf(bytes[2 + (bytes[1] & 0xFF) + 7] & 0xFF));
		}
		return result;
	}

	private static List<String> diff(byte[] expected, byte[] actual) {
		List<String> result = new ArrayList<>();
		if (!Arrays.equals(expected, actual)) {
			result.add(Arrays.toString(expected) + " != " + Arrays.toString(actual));
		}
		return result;
	}

	public static Test suite() {
		return KBSetup.getSingleKBTest(ServiceTestSetup.createSetup(TestBusSessionRoundTrips.class,
			ModelService.Module.INSTANCE, LabelProviderService.Module.INSTANCE, PersonManager.Module.INSTANCE));
	}

}
