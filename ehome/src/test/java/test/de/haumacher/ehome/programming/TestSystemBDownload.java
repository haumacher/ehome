/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package test.de.haumacher.ehome.programming;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;
import test.com.top_logic.basic.module.ServiceTestSetup;
import test.com.top_logic.knowledge.KBSetup;
import test.de.haumacher.ehome.importer.SharedData;
import test.de.haumacher.ehome.roundtrip.TestRoundTrip;

import com.top_logic.basic.util.ResKey;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.wrap.person.PersonManager;
import com.top_logic.layout.provider.LabelProviderService;
import com.top_logic.model.TLObject;
import com.top_logic.util.Resources;
import com.top_logic.util.model.ModelService;

import de.haumacher.ehome.model.operational.Parameter;
import de.haumacher.ehome.model.operational.ParameterView;
import de.haumacher.ehome.model.operational.Program;
import de.haumacher.ehome.programming.DeviceConfiguration;
import de.haumacher.ehome.programming.DeviceSettings;
import de.haumacher.ehome.programming.DownloadImage;
import de.haumacher.ehome.programming.DownloadImage.Block;
import de.haumacher.ehome.programming.download.DeviceComparison;
import de.haumacher.ehome.programming.download.DownloadExecutor;
import de.haumacher.ehome.programming.download.DownloadPlan;
import de.haumacher.ehome.programming.download.DownloadPlanner;
import de.haumacher.ehome.programming.download.LoadControls;
import de.haumacher.ehome.programming.download.Operation;
import de.haumacher.ehome.programming.download.ReadOut;
import de.haumacher.ehome.programming.download.RestoreJob;
import de.haumacher.ehome.programming.download.Snapshot;
import de.haumacher.ehome.scan.ReadBack;

/**
 * The download of a program of System B (mask 07B0, relative segments, haumacher/ehome #236) with the artificial
 * fixture <code>src/test/fixtures/TestSystemB.knxproj</code> (see <code>make-fixtures.py</code>): its parameters in
 * the relative segment of load state machine 4, its objects counting from 1, the tables in the relative segments of
 * the load state machines 1 to 3, the mask's merged procedure with the program's allocation, write, comparisons and
 * download stamps.
 *
 * <p>
 * The image has the tables of System B (counts of two bytes, associations of four bytes, the object table computed
 * from the objects). A complete download into a device in memory ({@link MockDevice}, which places each relative
 * segment itself and names its start in property 7) allocates the segments (the tables with their lengths, the
 * mask's procedure naming 2), reads their starts, writes them there and leaves exactly the expected memory, program
 * version and download stamps. A download of the parameters only allocates the segment again without filling it,
 * checks that the device kept its place and writes the parameters there. A comparison of relative memory that fails
 * reports the program's message. The read-out finds the segments where the device placed them and the comparison
 * finds every block identical; the read-back recovers a changed parameter.
 * </p>
 *
 * <p>
 * The restore of a snapshot (haumacher/ehome #237): the restore of a read-out taken right after a download is that
 * download; after another configuration downloaded into a device placing every segment anew, the restore allocates
 * the segments again, writes the snapshot's memory at the new starts and the stamps of that memory, and a device
 * holding the snapshot (wherever its segments lie) is recognized. A snapshot lacking a byte the restore writes into
 * a relative segment, or the start of a segment, is refused with the reason.
 * </p>
 *
 * <p>
 * Runs in the database shared with the other tests and deletes its project again; the program of the fixture stays.
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestSystemBDownload extends BasicTestCase {

	private static final String FIXTURE = "src/test/fixtures/TestSystemB.knxproj";

	private static final String PROGRAM = "M-0008_A-FF92-01-0000";

	private static final String SWITCH_ON = PROGRAM + "_P-1_R-1";

	private static final String DELAY = PROGRAM + "_P-2_R-1";

	private static final String MESSAGE_EN = "The device holds no valid configuration.";

	/** The address table: 4 group addresses 1/1/1 to 1/1/4. */
	private static final String ADDRESS_TABLE = "00040901090209030904";

	/** The association table: (1, 1), (2, 2), (3, 3), (4, 3). */
	private static final String ASSOCIATION_TABLE = "000400010001000200020003000300040003";

	/**
	 * The object table: 4 objects; "Schalten" write, communication, low (17), 1 bit; "Status" transmit, read on init,
	 * read, communication, low (6F), 1 bit; "Wert" write, communication, low (17), 2 bytes (08); "Wiederherstellen",
	 * switched off by the default of "Einschaltverhalten", empty as ETS writes an object not in effect (00 00, the
	 * loaded image ETS 6 records of a device of System B).
	 */
	private static final String OBJECT_TABLE = "00041700" + "6f00" + "1708" + "0000";

	/** The parameter segment with the defaults: "Ein" at 0, 300 at 2, the byte 12 outside the image (FF filled). */
	private static final String PARAMETERS = "0101012c112233445566778899aabb01";

	public void testSystemB() throws Exception {
		List<TLObject> projects = new ArrayList<>();
		try {
			TestRoundTrip.importArchive(Files.readAllBytes(Path.of(FIXTURE)), projects);
			TLObject device = SharedData.within("ehome.physical:Device", projects).get(0);
			Program program = DeviceConfiguration.program(device);
			assertEquals(PROGRAM, program.getExtId());

			checkImage(device);
			MockDevice mock = checkFullDownload(device);
			checkReadOut(device, mock);
			checkParametersOnly(device, mock);
			checkReadBack(device, program, mock);
			checkCompareFailure(device, program);
			checkRestore(device, program);
		} finally {
			SharedData.deleteProjects(projects);
		}
	}

	/**
	 * The image: the parameter segment and the three tables in the relative segments of their load state machines.
	 */
	private static void checkImage(TLObject device) {
		DownloadImage image = DownloadImage.compute(device);
		assertEquals(image.dump(), List.of(), image.getProblems());
		assertEquals(List.of(1, 2, 3, 4), image.relativeStateMachines());
		assertRelative(image.getAddressTable(), 1, ADDRESS_TABLE);
		assertRelative(image.getAssociationTable(), 2, ASSOCIATION_TABLE);
		assertRelative(image.getObjectTable(), 3, OBJECT_TABLE);
		Block segment = image.getSegments().get(0);
		assertEquals(Integer.valueOf(4), segment.stateMachine());
		assertEquals(0, segment.address());
		assertEquals(PARAMETERS, hex(segment.data()));
		assertEquals(0, segment.mask()[12]);
	}

	/**
	 * The complete download: each segment allocated (the parameters filled with FF), its start read, its memory
	 * written there; the program version, the stamps and the load states as expected.
	 */
	private static MockDevice checkFullDownload(TLObject device) throws Exception {
		DownloadPlan plan = DownloadPlanner.plan(device, DownloadPlan.Kind.FULL);
		assertEquals(plan.dump(), List.of(), plan.getProblems());

		// The allocations, each followed by the read of the segment's start: the tables with their lengths.
		List<String> allocations = new ArrayList<>();
		for (Operation operation : plan.getOperations()) {
			if (operation instanceof Operation.LoadControl control && control.control()[1] == LoadControls.SEGMENT_RELATIVE
				&& control.control()[0] == LoadControls.EVENT_ADDITIONAL) {
				allocations.add(control.objectIndex() + ":" + hex(control.control()));
				Operation next = plan.getOperations().get(plan.getOperations().indexOf(operation) + 1);
				assertEquals(new Operation.ReadSegmentStart(operation.step(), control.objectIndex()), next);
			}
		}
		assertEquals(List.of("4:030b000000100" + "1ff0000", "3:030b0000000a" + "00000000", "1:030b0000000a" + "00000000",
			"2:030b00000012" + "00000000"), allocations);
		assertEquals("Allocate a relative segment of 16 bytes filled with FF",
			english(LoadControls.describe(HexFormat.of().parseHex("030b00000010" + "01ff0000"))));

		MockDevice mock = device(plan);
		DownloadExecutor.Result result = execute(plan, mock);
		assertTrue(result.failure(), result.success());

		// The segments where the device placed them, in the order of their allocation.
		assertEquals(Integer.valueOf(0x6000), mock.segmentStart(4));
		assertEquals(Integer.valueOf(0x6010), mock.segmentStart(3));
		assertEquals(Integer.valueOf(0x6020), mock.segmentStart(1));
		assertEquals(Integer.valueOf(0x6030), mock.segmentStart(2));
		assertEquals(PARAMETERS.replace("8899aabb", "88ffaabb"), hex(mock.memory(), 0x6000, 16));
		assertEquals(OBJECT_TABLE, hex(mock.memory(), 0x6010, 10));
		assertEquals(ADDRESS_TABLE, hex(mock.memory(), 0x6020, 10));
		assertEquals(ASSOCIATION_TABLE, hex(mock.memory(), 0x6030, 18));

		// The program version written into its property (the mask's procedure names it as zeros), and checked.
		assertTrue(mock.calls().toString(), mock.calls().contains("writeProperty 4 13 1 1 0008ff9201"));
		assertTrue(mock.calls().toString(), mock.calls().contains("writeProperty 5 13 1 1 0000000000"));
		for (int lsm = 1; lsm <= 5; lsm++) {
			assertEquals(LoadControls.STATE_LOADED, mock.state(lsm));
		}

		// The download stamps of the four segments: length, access FF, CRC of the memory.
		assertStamp(mock, 1, 0x6020, 10);
		assertStamp(mock, 2, 0x6030, 18);
		assertStamp(mock, 3, 0x6010, 10);
		assertStamp(mock, 4, 0x6000, 16);
		return mock;
	}

	/**
	 * The read-out reads the segments where the device placed them; the comparison with the plan finds every block
	 * identical (the byte 12, outside the image, not compared).
	 */
	private static void checkReadOut(TLObject device, MockDevice mock) throws Exception {
		Snapshot snapshot = ReadOut.read(device, mock, (number, count, block) -> {
			// No progress.
		});
		assertEquals(List.of(), snapshot.getNotes());
		assertEquals(Integer.valueOf(0x6020), snapshot.getAddressTable());
		assertEquals(Integer.valueOf(0x6030), snapshot.getAssociationTable());
		assertEquals(Integer.valueOf(0x6000), snapshot.segmentStarts().get(4));
		DeviceComparison.Result result = DeviceComparison.compare(DeviceConfiguration.program(device),
			DownloadPlanner.plan(device, DownloadPlan.Kind.FULL), snapshot);
		assertEquals(4, result.blocks().size());
		for (DeviceComparison.BlockResult block : result.blocks()) {
			assertTrue(block.name() + ": " + block.differences() + " " + block.failure(), block.identical());
		}

		// A byte of the parameters changed in the device is found at its place.
		byte old = mock.memory()[0x6002];
		mock.memory()[0x6002] = 0x55;
		try {
			Snapshot changed = ReadOut.read(device, mock, (number, count, block) -> {
				// No progress.
			});
			DeviceComparison.Result differing = DeviceComparison.compare(DeviceConfiguration.program(device),
				DownloadPlanner.plan(device, DownloadPlan.Kind.FULL), changed);
			assertEquals(3, differing.identicalBlocks());
			assertTrue(differing.blocks().stream().anyMatch(b -> b.different().equals(List.of(0x6002))));
		} finally {
			mock.memory()[0x6002] = old;
		}
	}

	/**
	 * The parameters only: the table references read before, the segment allocated again without fill, the device
	 * checked to have kept it in place, the parameters written there; the stamp of the parameter segment, whose byte
	 * 12 the download neither writes nor fills, is the device's.
	 */
	private static void checkParametersOnly(TLObject device, MockDevice mock) throws Exception {
		set(device, view(device, DELAY), 500);
		DownloadPlan plan = DownloadPlanner.plan(device, DownloadPlan.Kind.PARAMETERS);
		assertEquals(plan.dump(), List.of(), plan.getProblems());
		assertTrue(plan.dump(), plan.getOperations().stream()
			.anyMatch(o -> o.equals(new Operation.RememberProperty(o.step(), 4, LoadControls.PID_TABLE_REFERENCE))));
		assertTrue(plan.dump(), plan.getOperations().stream().anyMatch(
			o -> o.equals(new Operation.CompareRememberedProperty(o.step(), 4, LoadControls.PID_TABLE_REFERENCE))));
		assertTrue(plan.dump(), plan.getOperations().stream().anyMatch(o -> o instanceof Operation.Skip skip
			&& english(skip.reason()).startsWith("The download stamp of the relative segment of load state machine 4")));
		// The application is checked before anything is written.
		assertTrue(plan.dump(), plan.getOperations().get(plan.getOperations().indexOf(plan.getOperations().stream()
			.filter(Operation::writes).findFirst().orElseThrow()) - 1) instanceof Operation.ApplicationCheck);

		mock.calls().clear();
		mock.setMemory(0x600C, new byte[] { 0x42 });
		DownloadExecutor.Result result = execute(plan, mock);
		assertTrue(result.failure(), result.success());
		assertEquals(Integer.valueOf(0x6000), mock.segmentStart(4));
		// 500 at offset 2, the byte 12 kept.
		assertEquals("010101f4112233445566778842aabb01", hex(mock.memory(), 0x6000, 16));
		assertFalse(mock.calls().toString(), mock.calls().stream().anyMatch(c -> c.startsWith("writeProperty 4 27")));
	}

	/**
	 * The read-back recovers the parameter changed in the device (500 where the project says the default) and proves
	 * the device's memory.
	 */
	private static void checkReadBack(TLObject device, Program program, MockDevice mock) throws Exception {
		set(device, view(device, DELAY), null);
		ReadBack.Report report = ReadBack.takeOver(device, ReadBack.read(device, mock, (done, total, what) -> {
			// No progress.
		}));
		assertTrue(report.problems() + " " + report.differences(), report.identical());
		assertEquals(4, report.connections());
		assertTrue(report.compared() > 0);
		assertEquals("010101f4", hex(Arrays.copyOf(DownloadImage.compute(device).getSegments().get(0).data(), 4)));
		assertNotNull(program);
	}

	/**
	 * With "Einschaltverhalten" 2: the MDT form "the memory at offset 15 of the device's segment must not hold FF"
	 * runs before anything is written, at the segment the device holds; FF fails with the program's message.
	 */
	private static void checkCompareFailure(TLObject device, Program program) throws Exception {
		set(device, view(device, SWITCH_ON), 2);
		try {
			DownloadPlan plan = DownloadPlanner.plan(device, DownloadPlan.Kind.FULL);
			assertEquals(plan.dump(), List.of(), plan.getProblems());
			Operation.CompareRelativeMemory compare = plan.getOperations().stream()
				.filter(o -> o instanceof Operation.CompareRelativeMemory c && c.inverted())
				.map(Operation.CompareRelativeMemory.class::cast).findFirst().orElseThrow();
			assertEquals("In the relative segment of load state machine 4, from its start: "
				+ "Check that memory 000F-000F differs from FF under the mask FF", english(compare.description()));

			// A device holding a valid configuration passes.
			MockDevice valid = device(plan).segment(4, 0x7000, 16);
			valid.setMemory(0x700F, new byte[] { 0x01 });
			DownloadExecutor.Result passed = execute(plan, valid);
			assertTrue(passed.failure(), passed.success());
			assertEquals(Integer.valueOf(0x7000), valid.segmentStart(4));

			// FF there: the program's message, the technical reason naming the address in the device.
			MockDevice invalid = device(plan).segment(4, 0x7000, 16);
			invalid.setMemory(0x700F, new byte[] { (byte) 0xFF });
			DownloadExecutor.Result failed = execute(plan, invalid);
			assertSame(compare, failed.failed());
			assertTrue(failed.mismatch());
			assertEquals(MESSAGE_EN + " (Memory 700F holds FF, expected a value other than FF under the mask FF. "
				+ "(the segment of load state machine 4 starts at 7000))", english(failed.reason()));
			assertEquals(0, invalid.writes());
			String de = Resources.getInstance(Locale.GERMAN).getString(failed.reason());
			assertTrue(de, de.startsWith("Das Gerät hat keine gültige Konfiguration. ("));
		} finally {
			set(device, view(device, SWITCH_ON), null);
		}
		assertNotNull(program);
	}

	/**
	 * The restore of a snapshot into a device placing its relative segments anew on every allocation.
	 */
	private static void checkRestore(TLObject device, Program program) throws Exception {
		// The project's configuration (the defaults) downloaded and read out: snapshot A.
		set(device, view(device, DELAY), null);
		DownloadPlan download = DownloadPlanner.plan(device, DownloadPlan.Kind.FULL);
		assertEquals(download.dump(), List.of(), download.getProblems());
		MockDevice mock = device(download).setRelocating(true);
		assertTrue(execute(download, mock).success());
		Snapshot a = read(program, download, mock);
		assertTrue(a.isComplete());
		Map<Integer, Integer> startsA = a.segmentStarts();
		byte[] memoryA = mock.memory().clone();
		Map<Integer, String> stampsA = new java.util.HashMap<>();
		for (int lsm = 1; lsm <= 4; lsm++) {
			assertEquals(mock.segmentStart(lsm), startsA.get(lsm));
			stampsA.put(lsm, hex(mock.readProperty(lsm, 27, 1, 1)));
		}
		// The restore of a read-out taken right after a download is that download.
		assertEquals(download.dump(), DownloadPlanner.restore(device, a, false).dump());

		// Another configuration downloaded, the segments placed anew.
		set(device, view(device, DELAY), 500);
		try {
			DownloadPlan changed = DownloadPlanner.plan(device, DownloadPlan.Kind.FULL);
			assertTrue(execute(changed, mock).success());
		} finally {
			set(device, view(device, DELAY), null);
		}
		assertFalse(startsA.get(4).equals(mock.segmentStart(4)));
		assertEquals("01f4", hex(mock.memory(), mock.segmentStart(4) + 2, 2));
		DownloadPlan restore = DownloadPlanner.restore(device, a, false);
		assertEquals(restore.dump(), List.of(), restore.getProblems());
		assertFalse(RestoreJob.holds(program, restore, a, read(program, restore, mock)));

		// The restore: each segment allocated again (elsewhere), A's memory at the new starts, A's stamps.
		assertTrue(execute(restore, mock).success());
		for (int lsm = 1; lsm <= 4; lsm++) {
			int start = mock.segmentStart(lsm);
			int size = mock.segmentSize(lsm);
			assertFalse("segment " + lsm, startsA.get(lsm).intValue() == start);
			assertEquals("segment " + lsm, hex(memoryA, startsA.get(lsm), size), hex(mock.memory(), start, size));
			assertEquals("stamp " + lsm, stampsA.get(lsm), hex(mock.readProperty(lsm, 27, 1, 1)));
		}
		assertEquals(PARAMETERS.replace("8899aabb", "88ffaabb"), hex(mock.memory(), mock.segmentStart(4), 16));
		for (int lsm = 1; lsm <= 5; lsm++) {
			assertEquals(LoadControls.STATE_LOADED, mock.state(lsm));
		}
		assertEquals("0008ff9201", hex(mock.readProperty(4, 13, 1, 1)));

		// The device holds A, its segments elsewhere than A found them.
		Snapshot after = read(program, restore, mock);
		assertTrue(RestoreJob.holds(program, restore, a, after));
		DeviceComparison.Result comparison = DeviceComparison.compare(program, restore, after);
		assertEquals(comparison.blocks().toString(), comparison.blocks().size(), comparison.identicalBlocks());

		// Refused: a byte of the parameters the restore writes not in the snapshot, a segment without its start.
		Snapshot unknown = copy(a, startsA.get(4) + 2, null);
		assertEquals(List.of("The snapshot does not hold 1 bytes the restore writes into the relative segment of "
			+ "load state machine 4, at the offsets 0002."), problems(device, unknown));
		Snapshot noStart = copy(a, null, "4/" + LoadControls.PID_TABLE_REFERENCE);
		assertEquals(List.of("The snapshot holds no start of the relative segment of load state machine 4."),
			problems(device, noStart));
	}

	private static List<String> problems(TLObject device, Snapshot snapshot) {
		return DownloadPlanner.restore(device, snapshot, false).getProblems().stream().map(TestSystemBDownload::english)
			.toList();
	}

	private static Snapshot read(Program program, DownloadPlan plan, MockDevice mock) throws Exception {
		return ReadOut.read(program, plan, mock, (number, count, block) -> {
			// No progress.
		});
	}

	/**
	 * A copy of the snapshot, the byte at the given address unknown, the given property left out.
	 */
	private static Snapshot copy(Snapshot snapshot, Integer unknown, String without) {
		Snapshot result = new Snapshot()
			.setAddress(snapshot.getAddress())
			.setDescriptor(snapshot.getDescriptor())
			.setProgram(snapshot.getProgram())
			.setProgramVersion(snapshot.getProgramVersion())
			.setAddressTable(snapshot.getAddressTable())
			.setAssociationTable(snapshot.getAssociationTable());
		for (Snapshot.LoadState state : snapshot.getLoadStates()) {
			result.setLoadState(state.stateMachine(), state.state());
		}
		for (Map.Entry<String, byte[]> property : snapshot.getProperties().entrySet()) {
			if (!property.getKey().equals(without)) {
				String[] key = property.getKey().split("/");
				result.setProperty(Integer.parseInt(key[0]), Integer.parseInt(key[1]), property.getValue());
			}
		}
		for (Snapshot.Range range : snapshot.ranges()) {
			if (unknown != null && unknown >= range.address() && unknown < range.end()) {
				int position = unknown - range.address();
				result.put(range.address(), Arrays.copyOf(range.data(), position));
				result.unknown(unknown, 1);
				result.put(unknown + 1, Arrays.copyOfRange(range.data(), position + 1, range.data().length));
			} else {
				result.put(range.address(), range.data());
			}
		}
		return result.setComplete(true);
	}

	private static void assertStamp(MockDevice mock, int lsm, int start, int length) throws Exception {
		byte[] expected = LoadControls.stamp(0xFF, Arrays.copyOfRange(mock.memory(), start, start + length));
		assertEquals(hex(expected), hex(mock.readProperty(lsm, 27, 1, 1)));
	}

	private static void assertRelative(Block block, int lsm, String data) {
		assertNotNull(block);
		assertEquals(Integer.valueOf(lsm), block.stateMachine());
		assertEquals(0, block.address());
		assertEquals(data, hex(block.data()));
	}

	/**
	 * A device of mask 07B0 of the program's manufacturer without a PEI program (its pointer 0).
	 */
	private static MockDevice device(DownloadPlan plan) {
		return new MockDevice().setDescriptor("07b0").manufacturerOf(plan).setProperty(5, 7, "00000000");
	}

	private static DownloadExecutor.Result execute(DownloadPlan plan, MockDevice device) throws InterruptedException {
		return new DownloadExecutor(ms -> {
			// No wait.
		}).execute(plan, device, (number, count, operation) -> {
			// No progress.
		});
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

	private static void set(TLObject device, ParameterView view, Integer value) {
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			DeviceSettings.setValue(device, view, value == null ? null : Long.valueOf(value.longValue()));
			tx.commit();
		}
	}

	private static String english(ResKey key) {
		return Resources.getInstance(Locale.ENGLISH).getString(key);
	}

	private static String hex(byte[] data) {
		return HexFormat.of().formatHex(data);
	}

	private static String hex(byte[] data, int offset, int length) {
		return hex(Arrays.copyOfRange(data, offset, offset + length));
	}

	public static Test suite() {
		return KBSetup.getSingleKBTest(ServiceTestSetup.createSetup(TestSystemBDownload.class,
			ModelService.Module.INSTANCE, LabelProviderService.Module.INSTANCE, PersonManager.Module.INSTANCE));
	}

}
