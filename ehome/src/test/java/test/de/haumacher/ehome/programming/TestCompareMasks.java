/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package test.de.haumacher.ehome.programming;

import static test.de.haumacher.ehome.importer.TestEtsImport.instances;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

import javax.xml.parsers.DocumentBuilderFactory;

import junit.framework.Test;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import test.com.top_logic.basic.BasicTestCase;
import test.com.top_logic.basic.module.ServiceTestSetup;
import test.com.top_logic.knowledge.KBSetup;
import test.de.haumacher.ehome.importer.SharedData;
import test.de.haumacher.ehome.importer.TestEtsImport;
import test.de.haumacher.ehome.roundtrip.KnxprojDiff;
import test.de.haumacher.ehome.roundtrip.TestRoundTrip;

import com.top_logic.basic.logging.Level;
import com.top_logic.basic.util.ResKey;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.wrap.person.PersonManager;
import com.top_logic.layout.provider.LabelProviderService;
import com.top_logic.model.TLObject;
import com.top_logic.util.Resources;
import com.top_logic.util.model.ModelService;

import de.haumacher.ehome.importer.Importer;
import de.haumacher.ehome.model.core.Externalized;
import de.haumacher.ehome.model.operational.LoadCase;
import de.haumacher.ehome.model.operational.LoadProcedure;
import de.haumacher.ehome.model.operational.LoadStep;
import de.haumacher.ehome.model.operational.Parameter;
import de.haumacher.ehome.model.operational.ParameterView;
import de.haumacher.ehome.model.operational.Program;
import de.haumacher.ehome.programming.DeviceSettings;
import de.haumacher.ehome.programming.LoadProcedures;
import de.haumacher.ehome.programming.ParameterEncoding;
import de.haumacher.ehome.programming.download.DownloadExecutor;
import de.haumacher.ehome.programming.download.DownloadPlan;
import de.haumacher.ehome.programming.download.DownloadPlanner;
import de.haumacher.ehome.programming.download.Operation;
import de.haumacher.ehome.scan.CatalogMatch;

/**
 * The mask and the inversion of the comparisons among the steps of a load procedure (ETS 5 and 6:
 * <code>Mask</code> and <code>Invert</code> of <code>LdCtrlCompareProp</code>, <code>LdCtrlCompareMem</code> and
 * <code>LdCtrlCompareRelMem</code>, haumacher/ehome #234), with the artificial fixture
 * <code>src/test/fixtures/TestCompareMasks.knxproj</code> (see <code>make-fixtures.py</code>): property 201 compared
 * with 0130 under the mask 01F0, memory 48B0 with A5 under the mask F0; in the case 2 of a switch on "Send state" the
 * MDT form "memory 48B1 must not hold FF" (<code>InlineData="FF" Mask="FF" Invert="true"</code>) reporting a message
 * of the program; in its case 0 an inverted, masked comparison of relative memory and an inverted comparison of
 * property 202.
 *
 * <p>
 * The import reads mask and inversion without a warning. A download compares the masked bits only and, inverted,
 * fails on equal values, reporting the program's message with the mask and the inversion in the technical
 * reason. A comparison of relative memory is refused by the planner on this mask (7.5 has no relative memory),
 * visibly. Only a
 * comparison of every bit, not inverted, names a value of the device (the hardware type of a program). A program
 * an earlier import left without mask and inversion is completed by the next import of its file, once; importing it
 * again adds nothing. The <code>.knxproj</code> export writes both back.
 * </p>
 *
 * <p>
 * Runs in the database shared with the other tests and deletes its projects again; the program of the fixture
 * stays.
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestCompareMasks extends BasicTestCase {

	private static final String FIXTURE = "src/test/fixtures/TestCompareMasks.knxproj";

	private static final String PROGRAM = "M-0083_A-FF77-01-0000";

	private static final String SEND_STATE = PROGRAM + "_P-5026_R-5026";

	/** The actuator 1.3.5. */
	private static final String ACTUATOR = "P-0563-0_DI-3";

	private static final String MESSAGE_EN = "The device has no configuration of the time switch yet.";

	private static final String MESSAGE_DE = "Das Gerät hat noch keine Konfiguration der Zeitschaltuhr.";

	private static final String COMPLETED = "INFO_LOAD_PROCEDURES_COMPLETED__PROGRAM";

	/** The steps of the program: kind, address or property, data, mask, inversion. */
	private static final List<String> STEPS = List.of(
		"CompareProp 78 00000000030D00000000",
		"CompareProp 201 0130 mask=01F0",
		"CompareMem 18608 A5 mask=F0",
		"CompareMem 18609 FF mask=FF inverted",
		"CompareRelMem 932 FF mask=FF inverted",
		"CompareProp 202 00 inverted");

	public void testCompareMasks() throws Exception {
		byte[] original = Files.readAllBytes(Path.of(FIXTURE));
		List<TLObject> projects = new ArrayList<>();
		try {
			Importer importer = TestRoundTrip.importArchive(original, projects);
			assertEquals(List.of(), problems(importer));
			assertEquals(List.of(), unknownElements(importer));

			Program program = program();
			assertEquals(Integer.valueOf(Program.LOAD_PROCEDURES_REVISION), program.getLoadProceduresRead());
			assertEquals(STEPS, compares(program));

			// Only a comparison of every bit, not inverted, names the value: the hardware type.
			assertEquals("00000000030D00000000", HexFormat.of().withUpperCase()
				.formatHex(CatalogMatch.comparedHardwareType(program)));
			List<Boolean> values = new ArrayList<>();
			for (LoadStep step : compareSteps(program)) {
				values.add(Boolean.valueOf(step.comparesValue()));
			}
			assertEquals(List.of(true, false, false, false, false, false), values);

			TLObject device = SharedData.within("ehome.physical:Device", projects).stream()
				.filter(d -> ACTUATOR.equals(((Externalized) d).getExtId())).findFirst().orElseThrow();
			checkMasked(device);
			checkInverted(device, program);
			checkRelativeMemory(device, program);

			checkCompletion(original, projects, program);

			// The export writes mask and inversion back: the round trip of the load procedure loses nothing.
			int stepCount = instances("ehome.operational:LoadStep").size();
			byte[] exported = TestRoundTrip.export(projects.get(0));
			String programXml = new String(KnxprojDiff.unzip(exported).get("M-0083/" + PROGRAM + ".xml"),
				StandardCharsets.UTF_8);
			assertTrue(programXml, programXml.contains("Mask=\"01F0\""));
			assertTrue(programXml, programXml.contains("Invert=\"true\""));
			assertEquals(canonical(element(original, "LoadProcedures")), canonical(element(exported, "LoadProcedures")));

			// Importing the export again adds nothing and keeps mask and inversion.
			Importer reimport = TestRoundTrip.importArchive(exported, projects);
			assertEquals(List.of(), problems(reimport));
			assertEquals(0, completions(reimport));
			assertEquals(stepCount, instances("ehome.operational:LoadStep").size());
			assertEquals(STEPS, compares(program));
		} finally {
			SharedData.deleteProjects(projects);
		}
	}

	/**
	 * With the default of "Send state": the masked comparisons of property 201 and memory 48B0 compare the bits of
	 * the mask only.
	 */
	private static void checkMasked(TLObject device) throws Exception {
		DownloadPlan plan = DownloadPlanner.plan(device, DownloadPlan.Kind.FULL);
		assertEquals(plan.dump(), List.of(), plan.getProblems());
		Operation.CompareProperty property = compareProperty(plan, 201);
		assertNotNull(plan.dump(), property);
		assertEquals("01 F0", hex(property.mask()));
		assertFalse(property.inverted());
		assertEquals("Compare object 0 property 201 with 01 30 under the mask 01 F0", english(property.description()));
		Operation.CompareMemory memory = compareMemory(plan, 0x48B0);
		assertNotNull(plan.dump(), memory);
		assertEquals("Compare memory 48B0-48B0 with A5 under the mask F0", english(memory.description()));
		assertNull("The switch takes no case with the default of Send state.", compareMemory(plan, 0x48B1));

		// The unmasked bits differ: the comparisons succeed (the download goes on beyond them).
		DownloadExecutor.Result result = execute(plan, device(plan));
		assertPassed(plan, result, property);
		assertPassed(plan, result, memory);

		// A masked bit of the property differs.
		result = execute(plan, device(plan).setPropertyElement(0, 201, 1, bytes("0030")));
		assertSame(property, result.failed());
		assertTrue(result.mismatch());
		assertEquals("Object 0 property 201 is 00 30, expected 01 30 under the mask 01 F0.", english(result.reason()));
		assertEquals("Objekt 0 Eigenschaft 201 ist 00 30, erwartet war unter der Maske 01 F0 01 30.",
			german(result.reason()));

		// A masked bit of the memory differs.
		result = execute(plan, device(plan).setMemory(0x48B0, bytes("B5")));
		assertSame(memory, result.failed());
		assertTrue(result.mismatch());
		assertEquals("Memory 48B0 holds B5, expected A5 under the mask F0.", english(result.reason()));
	}

	/**
	 * With "Send state" 2: the MDT form, "memory 48B1 must not hold FF", passes on another value and fails on FF
	 * with the program's message, the technical reason naming the inversion and the mask.
	 */
	private static void checkInverted(TLObject device, Program program) throws Exception {
		set(device, view(program, SEND_STATE), 2);
		try {
			DownloadPlan plan = DownloadPlanner.plan(device, DownloadPlan.Kind.FULL);
			assertEquals(plan.dump(), List.of(), plan.getProblems());
			Operation.CompareMemory inverted = compareMemory(plan, 0x48B1);
			assertNotNull(plan.dump(), inverted);
			assertTrue(inverted.inverted());
			assertEquals("Check that memory 48B1-48B1 differs from FF under the mask FF",
				english(inverted.description()));
			assertEquals(1, plan.getFailureMessages(inverted).size());

			// Any value other than FF passes.
			DownloadExecutor.Result result = execute(plan, device(plan).setMemory(0x48B1, bytes("7F")));
			assertPassed(plan, result, inverted);

			// FF fails: a CompareMismatch, reported with the program's message.
			result = execute(plan, device(plan).setMemory(0x48B1, bytes("FF")));
			assertSame(inverted, result.failed());
			assertTrue(result.mismatch());
			String en = english(result.reason());
			assertEquals(MESSAGE_EN + " (Memory 48B1 holds FF, expected a value other than FF under the mask FF.)", en);
			String de = german(result.reason());
			assertTrue(de, de.startsWith(MESSAGE_DE + " ("));
			assertTrue(de, de.contains("ein anderer Wert als FF"));
		} finally {
			set(device, view(program, SEND_STATE), null);
		}
	}

	/**
	 * With "Send state" 0: the comparison of relative memory is refused by the planner on mask 7.5 (no relative
	 * memory there), with its step named; the inverted comparison of property 202 is planned as such.
	 */
	private static void checkRelativeMemory(TLObject device, Program program) throws Exception {
		set(device, view(program, SEND_STATE), 0);
		try {
			DownloadPlan plan = DownloadPlanner.plan(device, DownloadPlan.Kind.FULL);
			assertFalse(plan.isExecutable());
			List<String> problems = plan.getProblems().stream().map(TestCompareMasks::english).toList();
			assertTrue(problems.toString(), problems.stream().anyMatch(p -> p.contains("CompareRelMem")));
			Operation.CompareProperty inverted = compareProperty(plan, 202);
			assertNotNull(plan.dump(), inverted);
			assertTrue(inverted.inverted());
			assertNull(inverted.mask());
			assertEquals("Check that object 0 property 202 differs from 00", english(inverted.description()));
		} finally {
			set(device, view(program, SEND_STATE), null);
		}
	}

	/**
	 * A program an earlier import read with the revision before the mask and inversion (its comparisons without
	 * them) is completed by the next import of its file, once; the import after it reads nothing again.
	 */
	private static void checkCompletion(byte[] original, List<TLObject> projects, Program program) throws Exception {
		int stepCount = instances("ehome.operational:LoadStep").size();
		int messageCount = instances("ehome.operational:ProgramMessage").size();
		int handlingCount = instances("ehome.operational:LoadErrorHandling").size();
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			for (LoadStep step : compareSteps(program)) {
				step.setCompareMask(null);
				step.setInverted(false);
			}
			// Read with the revision of the messages (haumacher/ehome #231).
			program.setLoadProceduresRead(Integer.valueOf(2));
			tx.commit();
		}
		assertFalse(compares(program).stream().anyMatch(s -> s.contains("mask") || s.contains("inverted")));

		Importer importer = TestRoundTrip.importArchive(original, projects);
		assertEquals(List.of(), problems(importer));
		assertEquals(1, completions(importer));
		assertEquals(Integer.valueOf(Program.LOAD_PROCEDURES_REVISION), program.getLoadProceduresRead());
		assertEquals(STEPS, compares(program));
		assertEquals(stepCount, instances("ehome.operational:LoadStep").size());
		assertEquals(messageCount, instances("ehome.operational:ProgramMessage").size());
		assertEquals(handlingCount, instances("ehome.operational:LoadErrorHandling").size());
		assertEquals(List.of(PROGRAM + "_M-1"), program.getMessages().stream().map(m -> m.getExtId()).toList());

		// Completed: the next import reads nothing again and adds nothing.
		Importer again = TestRoundTrip.importArchive(original, projects);
		assertEquals(List.of(), problems(again));
		assertEquals(0, completions(again));
		assertEquals(stepCount, instances("ehome.operational:LoadStep").size());
		assertEquals(messageCount, instances("ehome.operational:ProgramMessage").size());
		assertEquals(handlingCount, instances("ehome.operational:LoadErrorHandling").size());
		assertEquals(STEPS, compares(program));
	}

	private static long completions(Importer importer) {
		return importer.getMessages().stream().filter(m -> m.getMessage().toString().contains(COMPLETED)).count();
	}

	/**
	 * A device of mask 7.5 of the program's manufacturer with the hardware type the program compares, property 201
	 * 013F and memory 48B0 A7: equal to the expected values in the bits of the masks only.
	 */
	private static MockDevice device(DownloadPlan plan) {
		return new MockDevice().manufacturerOf(plan)
			.setPropertyElement(0, 78, 1, bytes("00000000030D00000000"))
			.setPropertyElement(0, 201, 1, bytes("013F"))
			.setMemory(0x48B0, bytes("A7"));
	}

	/**
	 * Asserts that the download performed the given operation successfully: it stopped (if at all) at a later one
	 * (the mock device does not answer everything a complete download reads afterwards).
	 */
	private static void assertPassed(DownloadPlan plan, DownloadExecutor.Result result, Operation operation) {
		assertTrue(result.failure(), result.done() > plan.getOperations().indexOf(operation));
	}

	private static DownloadExecutor.Result execute(DownloadPlan plan, MockDevice device) throws InterruptedException {
		return new DownloadExecutor(ms -> {
			// No wait.
		}).execute(plan, device, (number, count, operation) -> {
			// No progress.
		});
	}

	private static Operation.CompareProperty compareProperty(DownloadPlan plan, int propertyId) {
		for (Operation operation : plan.getOperations()) {
			if (operation instanceof Operation.CompareProperty compare && compare.propertyId() == propertyId
				&& !operation.step().isEmpty()) {
				return compare;
			}
		}
		return null;
	}

	private static Operation.CompareMemory compareMemory(DownloadPlan plan, int address) {
		for (Operation operation : plan.getOperations()) {
			if (operation instanceof Operation.CompareMemory compare && compare.address() == address) {
				return compare;
			}
		}
		return null;
	}

	/**
	 * The comparisons of the program: kind, property or address (offset), data, mask, inversion.
	 */
	private static List<String> compares(Program program) {
		List<String> result = new ArrayList<>();
		for (LoadStep step : compareSteps(program)) {
			String kind = step.getKind().getName();
			Object where = "CompareProp".equals(kind) ? step.getPropertyId()
				: "CompareMem".equals(kind) ? step.getAddress() : step.getOffset();
			byte[] mask = ParameterEncoding.toBytes(step.getCompareMask());
			result.add(kind + " " + where + " " + hexCompact(ParameterEncoding.toBytes(step.getInlineData()))
				+ (mask == null ? "" : " mask=" + hexCompact(mask)) + (step.getInverted() ? " inverted" : ""));
		}
		return result;
	}

	private static List<LoadStep> compareSteps(Program program) {
		List<LoadStep> result = new ArrayList<>();
		for (LoadProcedure procedure : program.getLoadProcedures()) {
			addSteps(result, procedure.getSteps());
		}
		return result.stream().filter(s -> s.getKind().getName().startsWith("Compare")).toList();
	}

	private static void addSteps(List<LoadStep> result, List<? extends LoadStep> steps) {
		for (LoadStep step : steps) {
			result.add(step);
			if (LoadProcedures.isSwitch(step)) {
				for (LoadCase alternative : step.getCases()) {
					addSteps(result, alternative.getSteps());
				}
			}
		}
	}

	/**
	 * The element of the given name in the program file of the fixture's program in the given archive.
	 */
	private static Element element(byte[] archive, String name) throws Exception {
		DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
		factory.setNamespaceAware(true);
		Document document = factory.newDocumentBuilder().parse(
			new ByteArrayInputStream(KnxprojDiff.unzip(archive).get("M-0083/" + PROGRAM + ".xml")));
		NodeList found = document.getElementsByTagNameNS("*", name);
		assertEquals(1, found.getLength());
		return (Element) found.item(0);
	}

	/**
	 * The given element as text: its name, its attributes sorted by name, its child elements indented.
	 */
	private static String canonical(Element element) {
		StringBuilder out = new StringBuilder();
		canonical(out, "", element);
		return out.toString();
	}

	private static void canonical(StringBuilder out, String indent, Element element) {
		out.append(indent).append(element.getLocalName());
		NamedNodeMap attributes = element.getAttributes();
		List<String> sorted = new ArrayList<>();
		for (int n = 0; n < attributes.getLength(); n++) {
			Node attribute = attributes.item(n);
			if (!attribute.getNodeName().startsWith("xmlns")) {
				sorted.add(attribute.getNodeName() + "=" + attribute.getNodeValue());
			}
		}
		sorted.sort(null);
		out.append(' ').append(sorted).append('\n');
		for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
			if (child instanceof Element nested) {
				canonical(out, indent + "  ", nested);
			}
		}
	}

	private static String english(ResKey key) {
		return Resources.getInstance(Locale.ENGLISH).getString(key);
	}

	private static String german(ResKey key) {
		return Resources.getInstance(Locale.GERMAN).getString(key);
	}

	private static String hex(byte[] data) {
		return HexFormat.ofDelimiter(" ").withUpperCase().formatHex(data);
	}

	private static String hexCompact(byte[] data) {
		return HexFormat.of().withUpperCase().formatHex(data);
	}

	private static byte[] bytes(String hex) {
		return HexFormat.of().parseHex(hex);
	}

	private static void set(TLObject device, ParameterView view, Integer value) {
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			DeviceSettings.setValue(device, view, value == null ? null : Long.valueOf(value.longValue()));
			tx.commit();
		}
	}

	private static Program program() {
		List<Program> programs = instances("ehome.operational:Program").stream().map(Program.class::cast)
			.filter(p -> PROGRAM.equals(p.getExtId())).toList();
		assertEquals(1, programs.size());
		return programs.get(0);
	}

	private static ParameterView view(Program program, String id) {
		for (Parameter parameter : program.getParameters()) {
			for (ParameterView view : parameter.getViews()) {
				if (id.equals(view.getExtId())) {
					return view;
				}
			}
		}
		throw new AssertionError("No parameter reference " + id);
	}

	/**
	 * The warnings and errors of the import, apart from those about the master data.
	 */
	private static List<String> problems(Importer importer) {
		return TestEtsImport.withoutMasterData(importer.getMessages()).stream()
			.filter(m -> m.getLevel() == Level.WARN || m.getLevel() == Level.ERROR || m.getLevel() == Level.FATAL)
			.map(m -> english(m.getMessage())).toList();
	}

	/**
	 * The messages of any level about an element the import does not know.
	 */
	private static List<String> unknownElements(Importer importer) {
		return importer.getMessages().stream().map(m -> english(m.getMessage()))
			.filter(text -> text.contains("Unknown element")).toList();
	}

	public static Test suite() {
		return KBSetup.getSingleKBTest(ServiceTestSetup.createSetup(TestCompareMasks.class,
			ModelService.Module.INSTANCE, LabelProviderService.Module.INSTANCE, PersonManager.Module.INSTANCE));
	}

}
