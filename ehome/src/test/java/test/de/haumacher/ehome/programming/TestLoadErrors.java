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
import de.haumacher.ehome.model.operational.LoadErrorHandling;
import de.haumacher.ehome.model.operational.LoadProcedure;
import de.haumacher.ehome.model.operational.LoadStep;
import de.haumacher.ehome.model.operational.Parameter;
import de.haumacher.ehome.model.operational.ParameterView;
import de.haumacher.ehome.model.operational.Program;
import de.haumacher.ehome.model.operational.ProgramMessage;
import de.haumacher.ehome.programming.DeviceSettings;
import de.haumacher.ehome.programming.LoadProcedures;
import de.haumacher.ehome.programming.download.DownloadExecutor;
import de.haumacher.ehome.programming.download.DownloadPlan;
import de.haumacher.ehome.programming.download.DownloadPlanner;
import de.haumacher.ehome.programming.download.Operation;

/**
 * The messages of an application program and the handlings of the failures of the steps of its load procedure
 * (ETS 5 and 6: <code>Static/Messages</code>, <code>OnError</code> of an <code>LdCtrl</code> step,
 * haumacher/ehome #231), with the artificial fixture <code>src/test/fixtures/TestLoadErrors.knxproj</code> (see
 * <code>make-fixtures.py</code>): the comparison of the hardware type reports message M-1 on a mismatch; a
 * comparison of property 201 in a case of a switch on "Send state" reports M-2 on a mismatch and M-3 when the
 * device does not have the property. The messages have English texts and German translations.
 *
 * <p>
 * The import reads both without a warning. A download whose step fails for a cause the step handles reports
 * the program's message in the language of the reader, with the technical reason as its detail; a failure for
 * another cause, or of an operation the planner adds, keeps the technical reason alone. A program an earlier
 * import left without its messages and handlings is completed by the next import of its file, once; importing
 * it again adds nothing. The <code>.knxproj</code> export writes both back.
 * </p>
 *
 * <p>
 * Runs in the database shared with the other tests and deletes its projects again; the program of the
 * fixture stays.
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestLoadErrors extends BasicTestCase {

	private static final String FIXTURE = "src/test/fixtures/TestLoadErrors.knxproj";

	private static final String PROGRAM = "M-0083_A-FF76-01-0000";

	private static final String SEND_STATE = PROGRAM + "_P-5026_R-5026";

	/** The actuator 1.3.5. */
	private static final String ACTUATOR = "P-0563-0_DI-3";

	private static final String HARDWARE_EN = "The program needs the hardware TEST-0076.";

	private static final String HARDWARE_DE = "Das Programm braucht die Hardware TEST-0076.";

	private static final String OLD_EN = "The device is too old for state messages: update it first.";

	private static final String OLD_DE = "Das Gerät ist zu alt für Statusmeldungen: Aktualisieren Sie es zuerst.";

	private static final String MISSING_EN = "The device has no state messages.";

	private static final String MISSING_DE = "Das Gerät hat keine Statusmeldungen.";

	private static final String COMPLETED = "INFO_LOAD_PROCEDURES_COMPLETED__PROGRAM";

	public void testLoadErrors() throws Exception {
		byte[] original = Files.readAllBytes(Path.of(FIXTURE));
		List<TLObject> projects = new ArrayList<>();
		try {
			Importer importer = TestRoundTrip.importArchive(original, projects);
			assertEquals(List.of(), problems(importer));
			assertEquals(List.of(), unknownElements(importer));

			Program program = program();
			assertEquals(Integer.valueOf(Program.LOAD_PROCEDURES_REVISION), program.getLoadProceduresRead());
			List<String> messages = messages(program);
			assertEquals(List.of(
				PROGRAM + "_M-1 Hardware_mismatch en=" + HARDWARE_EN + " de=" + HARDWARE_DE,
				PROGRAM + "_M-2 Version_too_old en=" + OLD_EN + " de=" + OLD_DE,
				PROGRAM + "_M-3 No_state_property en=" + MISSING_EN + " de=" + MISSING_DE), messages);
			List<String> handlings = handlings(program);
			assertEquals(List.of(
				"CompareProp 78: CompareMismatch " + PROGRAM + "_M-1",
				"CompareProp 201: CompareMismatch " + PROGRAM + "_M-2",
				"CompareProp 201: ResourceNotFound " + PROGRAM + "_M-3"), handlings);

			TLObject device = SharedData.within("ehome.physical:Device", projects).stream()
				.filter(d -> ACTUATOR.equals(((Externalized) d).getExtId())).findFirst().orElseThrow();
			checkDownloads(device, program);

			checkCompletion(original, projects, program, messages, handlings);

			// Importing the file again adds nothing.
			int messageCount = instances("ehome.operational:ProgramMessage").size();
			int handlingCount = instances("ehome.operational:LoadErrorHandling").size();
			Importer again = TestRoundTrip.importArchive(original, projects);
			assertEquals(List.of(), problems(again));
			assertEquals(messageCount, instances("ehome.operational:ProgramMessage").size());
			assertEquals(handlingCount, instances("ehome.operational:LoadErrorHandling").size());

			// The export writes both back: the round trip of the load procedure and the messages loses nothing.
			byte[] exported = TestRoundTrip.export(projects.get(0));
			String programXml = new String(KnxprojDiff.unzip(exported).get("M-0083/" + PROGRAM + ".xml"),
				StandardCharsets.UTF_8);
			assertTrue(programXml, programXml.contains(
				"<OnError Cause=\"CompareMismatch\" MessageRef=\"" + PROGRAM + "_M-1\""));
			assertTrue(programXml, programXml.contains(
				"<OnError Cause=\"ResourceNotFound\" MessageRef=\"" + PROGRAM + "_M-3\""));
			assertEquals(canonical(element(original, "LoadProcedures")), canonical(element(exported, "LoadProcedures")));
			assertEquals(canonical(element(original, "Messages")).replaceAll(" Text=[^,\\]]*", ""),
				canonical(element(exported, "Messages")).replaceAll(" Text=[^,\\]]*", ""));
			// The texts: German as the default language of the export, English as its translation.
			assertTrue(programXml, programXml.contains("Text=\"" + HARDWARE_DE + "\""));
			assertTrue(programXml, programXml.contains("Text=\"" + HARDWARE_EN + "\""));

			// Importing the export again adds nothing and keeps the texts.
			Importer reimport = TestRoundTrip.importArchive(exported, projects);
			assertEquals(List.of(), problems(reimport));
			assertEquals(messageCount, instances("ehome.operational:ProgramMessage").size());
			assertEquals(handlingCount, instances("ehome.operational:LoadErrorHandling").size());
			assertEquals(messages, messages(program));
			assertEquals(handlings, handlings(program));
		} finally {
			SharedData.deleteProjects(projects);
		}
	}

	/**
	 * A download failing at a step with a handling of the cause reports the program's message in the
	 * reader's language with the technical reason as its detail; otherwise the technical reason alone.
	 */
	private static void checkDownloads(TLObject device, Program program) throws Exception {
		DownloadPlan plan = DownloadPlanner.plan(device, DownloadPlan.Kind.FULL);
		assertEquals(plan.dump(), List.of(), plan.getProblems());
		Operation.CompareProperty hardware = compare(plan, 78);
		assertNull("The switch takes no case with the default of Send state.", compare(plan, 201));
		assertEquals(1, plan.getFailureMessages(hardware).size());
		// The checks the planner adds are not the step's: they keep their own reasons.
		for (Operation operation : plan.getOperations()) {
			if (operation.step().isEmpty()) {
				assertEquals(operation.describe(), List.of(), plan.getFailureMessages(operation));
			}
		}

		// Another hardware type: the program's message, with the values compared as detail.
		MockDevice other = device(plan).setPropertyElement(0, 78, 1, bytes("00000000030E00000000"));
		DownloadExecutor.Result result = execute(plan, other);
		assertSame(hardware, result.failed());
		assertTrue(result.mismatch());
		assertMessage(result.reason(), HARDWARE_EN, HARDWARE_DE, "03 0E");

		// The device does not answer the hardware type at all: a failure of the access, not a cause the step
		// handles.
		MockDevice silent = new MockDevice().manufacturerOf(plan);
		result = execute(plan, silent);
		assertSame(hardware, result.failed());
		String technical = english(result.reason());
		assertFalse(technical, technical.contains(HARDWARE_EN));

		// Send state 3 takes the case comparing property 201.
		set(device, view(program, SEND_STATE), 3);
		try {
			plan = DownloadPlanner.plan(device, DownloadPlan.Kind.FULL);
			assertEquals(plan.dump(), List.of(), plan.getProblems());
			Operation.CompareProperty state = compare(plan, 201);
			assertNotNull(plan.dump(), state);
			assertEquals(2, plan.getFailureMessages(state).size());

			// The device has another value: the message for a mismatch.
			MockDevice old = device(plan).setPropertyElement(0, 201, 1, bytes("00"));
			result = execute(plan, old);
			assertSame(state, result.failed());
			assertMessage(result.reason(), OLD_EN, OLD_DE, "00");

			// The device does not have the property: the message for a missing resource.
			MockDevice missing = device(plan).refuseMissingProperties();
			result = execute(plan, missing);
			assertSame(state, result.failed());
			assertMessage(result.reason(), MISSING_EN, MISSING_DE, "201");
		} finally {
			set(device, view(program, SEND_STATE), null);
		}
	}

	/**
	 * A device of mask 7.5 of the program's manufacturer with the hardware type the program compares, in
	 * which nothing else is set.
	 */
	private static MockDevice device(DownloadPlan plan) {
		return new MockDevice().manufacturerOf(plan).setPropertyElement(0, 78, 1, bytes("00000000030D00000000"));
	}

	private static DownloadExecutor.Result execute(DownloadPlan plan, MockDevice device) throws InterruptedException {
		return new DownloadExecutor(ms -> {
			// No wait.
		}).execute(plan, device, (number, count, operation) -> {
			// No progress.
		});
	}

	private static void assertMessage(ResKey reason, String english, String german, String detail) {
		String en = english(reason);
		String de = Resources.getInstance(Locale.GERMAN).getString(reason);
		assertTrue(en, en.startsWith(english + " ("));
		assertTrue(en, en.endsWith(")"));
		assertTrue(en, en.contains(detail));
		assertTrue(de, de.startsWith(german + " ("));
		assertTrue(de, de.contains(detail));
	}

	private static String english(ResKey key) {
		return Resources.getInstance(Locale.ENGLISH).getString(key);
	}

	private static Operation.CompareProperty compare(DownloadPlan plan, int propertyId) {
		for (Operation operation : plan.getOperations()) {
			if (operation instanceof Operation.CompareProperty compare && compare.propertyId() == propertyId
				&& !operation.step().isEmpty()) {
				return compare;
			}
		}
		return null;
	}

	/**
	 * A program an earlier import left without its messages and handlings (read with the revision of the load
	 * procedures before them) is completed by the next import of its file, once.
	 */
	private static void checkCompletion(byte[] original, List<TLObject> projects, Program program,
			List<String> messages, List<String> handlings) throws Exception {
		int messageCount = instances("ehome.operational:ProgramMessage").size();
		int handlingCount = instances("ehome.operational:LoadErrorHandling").size();
		int stepCount = instances("ehome.operational:LoadStep").size();
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			for (LoadStep step : allSteps(program)) {
				for (LoadErrorHandling handling : new ArrayList<>(step.getErrorHandlings())) {
					handling.tDelete();
				}
			}
			for (ProgramMessage message : new ArrayList<>(program.getMessages())) {
				message.tDelete();
			}
			// Read with the revision before the messages (haumacher/ehome #230).
			program.setLoadProceduresRead(Integer.valueOf(1));
			tx.commit();
		}
		assertEquals(List.of(), messages(program));
		assertEquals(List.of(), handlings(program));

		Importer importer = TestRoundTrip.importArchive(original, projects);
		assertEquals(List.of(), problems(importer));
		assertEquals(Integer.valueOf(Program.LOAD_PROCEDURES_REVISION), program.getLoadProceduresRead());
		assertEquals(1, completions(importer));
		assertEquals(messages, messages(program));
		assertEquals(handlings, handlings(program));
		assertEquals(messageCount, instances("ehome.operational:ProgramMessage").size());
		assertEquals(handlingCount, instances("ehome.operational:LoadErrorHandling").size());
		assertEquals(stepCount, instances("ehome.operational:LoadStep").size());

		// Completed: the next import reads nothing again. Also not for a program read with the revision of the
		// messages, since the file has nothing a newer revision reads (no mask, no inversion, haumacher/ehome
		// #234): the import marks it as read in the current revision.
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			program.setLoadProceduresRead(Integer.valueOf(2));
			tx.commit();
		}
		Importer again = TestRoundTrip.importArchive(original, projects);
		assertEquals(List.of(), problems(again));
		assertEquals(0, completions(again));
		assertEquals(Integer.valueOf(Program.LOAD_PROCEDURES_REVISION), program.getLoadProceduresRead());
		assertEquals(messageCount, instances("ehome.operational:ProgramMessage").size());
		assertEquals(handlingCount, instances("ehome.operational:LoadErrorHandling").size());
		assertEquals(stepCount, instances("ehome.operational:LoadStep").size());
	}

	private static long completions(Importer importer) {
		return importer.getMessages().stream().filter(m -> m.getMessage().toString().contains(COMPLETED)).count();
	}

	/**
	 * The messages of the program: ID, name, English and German text.
	 */
	private static List<String> messages(Program program) {
		List<String> result = new ArrayList<>();
		for (ProgramMessage message : program.getMessages()) {
			result.add(message.getExtId() + " " + message.getName() + " en=" + english(message.getText()) + " de="
				+ Resources.getInstance(Locale.GERMAN).getString(message.getText()));
		}
		return result;
	}

	/**
	 * The handlings of the failures of the steps of the program: the step, the cause, the message.
	 */
	private static List<String> handlings(Program program) {
		List<String> result = new ArrayList<>();
		for (LoadStep step : allSteps(program)) {
			for (LoadErrorHandling handling : step.getErrorHandlings()) {
				result.add(step.getKind().getName() + " " + step.getPropertyId() + ": " + handling.getCause().getName()
					+ " " + handling.getMessage().getExtId());
			}
		}
		return result;
	}

	private static List<LoadStep> allSteps(Program program) {
		List<LoadStep> result = new ArrayList<>();
		for (LoadProcedure procedure : program.getLoadProcedures()) {
			addSteps(result, procedure.getSteps());
		}
		return result;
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
			.map(m -> Resources.getInstance(Locale.ENGLISH).getString(m.getMessage())).toList();
	}

	/**
	 * The messages of any level about an element the import does not know.
	 */
	private static List<String> unknownElements(Importer importer) {
		return importer.getMessages().stream()
			.map(m -> Resources.getInstance(Locale.ENGLISH).getString(m.getMessage()))
			.filter(text -> text.contains("Unknown element")).toList();
	}

	public static Test suite() {
		return KBSetup.getSingleKBTest(ServiceTestSetup.createSetup(TestLoadErrors.class,
			ModelService.Module.INSTANCE, LabelProviderService.Module.INSTANCE, PersonManager.Module.INSTANCE));
	}

}
