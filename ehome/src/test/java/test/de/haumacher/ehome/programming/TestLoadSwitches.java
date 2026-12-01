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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
import de.haumacher.ehome.programming.download.DownloadPlan;
import de.haumacher.ehome.programming.download.DownloadPlanner;
import de.haumacher.ehome.programming.download.Operation;

/**
 * Switches among the steps of a load procedure (ETS 5 and 6: <code>choose</code>/<code>when</code> in a
 * <code>LoadProcedure</code>, haumacher/ehome #230), with the artificial fixture
 * <code>src/test/fixtures/TestLoadSwitches.knxproj</code> (see <code>make-fixtures.py</code>): a switch on
 * "Send state" after the comparison of the hardware type, with a case of two values, a case of a comparison
 * holding a nested switch on "Manual control" with a default case, and a default case; and a switch on
 * "Manual control" without a default case before the restart.
 *
 * <p>
 * The import reads the switches without a warning, in the order of the document. The plan of a download
 * runs the steps of the cases in effect with the device's values, at the place of the switch, chosen as
 * the parameter dialog chooses cases. Importing the program again adds nothing; a program an earlier import
 * left without its switches is completed. The <code>.knxproj</code> export writes the switches back, so
 * the round trip of the load procedure loses nothing.
 * </p>
 *
 * <p>
 * Runs in the database shared with the other tests and deletes its projects again; the program of the
 * fixture stays.
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestLoadSwitches extends BasicTestCase {

	private static final String FIXTURE = "src/test/fixtures/TestLoadSwitches.knxproj";

	private static final String PROGRAM = "M-0083_A-FF75-01-0000";

	private static final String SEND_STATE = PROGRAM + "_P-5026_R-5026";

	private static final String MANUAL = PROGRAM + "_P-9_R-15";

	/** The actuator 1.3.5. */
	private static final String ACTUATOR = "P-0563-0_DI-3";

	private static final Pattern LOAD_PROCEDURE = Pattern.compile("<LoadProcedure>.*?</LoadProcedure>", Pattern.DOTALL);

	/** The steps from the load of load state machine 1 to the end of its load, the same in every plan. */
	private static final List<String> LOAD = List.of("Unload LSM 1", "Unload LSM 2", "Unload LSM 3", "Load LSM 1",
		"AbsSegment LSM 1", "TaskSegment LSM 1", "LoadCompleted LSM 1", "Load LSM 2", "AbsSegment LSM 2",
		"TaskSegment LSM 2", "LoadCompleted LSM 2", "Load LSM 3", "AbsSegment LSM 3", "AbsSegment LSM 3",
		"AbsSegment LSM 3", "AbsSegment LSM 3", "TaskSegment LSM 3", "LoadCompleted LSM 3");

	public void testLoadSwitches() throws Exception {
		byte[] original = Files.readAllBytes(Path.of(FIXTURE));
		List<TLObject> projects = new ArrayList<>();
		try {
			Importer importer = TestRoundTrip.importArchive(original, projects);
			assertEquals(List.of(), problems(importer));

			Program program = program();
			assertEquals(Integer.valueOf(Program.LOAD_PROCEDURES_REVISION), program.getLoadProceduresRead());
			List<String> structure = structure(program);
			assertEquals(List.of(
				"Connect",
				"CompareProp",
				"Switch " + SEND_STATE,
				"  when 0 2",
				"    Delay 30",
				"    Delay 31",
				"  when >=3",
				"    Switch " + MANUAL,
				"      when !=0",
				"        Delay 40",
				"      default",
				"        Delay 41",
				"  default",
				"    Delay 32",
				"Unload", "Unload", "Unload", "Load", "AbsSegment", "TaskSegment", "LoadCompleted", "Load",
				"AbsSegment", "TaskSegment", "LoadCompleted", "Load", "AbsSegment", "AbsSegment", "AbsSegment",
				"AbsSegment", "TaskSegment", "LoadCompleted",
				"Switch " + MANUAL,
				"  when 2",
				"    Delay 20",
				"Restart",
				"Disconnect"), structure);

			TLObject device = SharedData.within("ehome.physical:Device", projects).stream()
				.filter(d -> ACTUATOR.equals(((Externalized) d).getExtId())).findFirst().orElseThrow();
			checkPlans(device, program);

			int steps = instances("ehome.operational:LoadStep").size();
			int cases = instances("ehome.operational:LoadCase").size();
			checkCompletion(original, projects, program, structure, steps, cases);

			// The export writes the switches back: the round trip of the load procedure loses nothing.
			byte[] exported = TestRoundTrip.export(projects.get(0));
			String programXml = new String(KnxprojDiff.unzip(exported).get("M-0083/" + PROGRAM + ".xml"),
				StandardCharsets.UTF_8);
			Matcher procedure = LOAD_PROCEDURE.matcher(programXml);
			assertTrue(procedure.find());
			String written = procedure.group();
			assertTrue(written, written.contains("<choose ParamRefId=\"" + SEND_STATE + "\">"));
			assertTrue(written, written.contains("<when test=\"0 2\">"));
			assertTrue(written, written.contains("<when test=\"&gt;=3\">"));
			assertTrue(written, written.contains("<when default=\"true\">"));
			assertTrue(written, written.contains("<choose ParamRefId=\"" + MANUAL + "\">"));
			// The load procedure of the export is the fixture's, element by element, attribute by attribute.
			assertEquals(canonical(loadProcedures(original)), canonical(loadProcedures(exported)));

			// Importing the export again adds no switch.
			Importer reimport = TestRoundTrip.importArchive(exported, projects);
			assertEquals(List.of(), problems(reimport));
			assertEquals(steps, instances("ehome.operational:LoadStep").size());
			assertEquals(structure, structure(program));
		} finally {
			SharedData.deleteProjects(projects);
		}
	}

	/**
	 * The plans of the device with its values: the steps of the cases in effect at the place of their switch.
	 */
	private static void checkPlans(TLObject device, Program program) {
		ParameterView sendState = view(program, SEND_STATE);
		ParameterView manual = view(program, MANUAL);

		// The defaults: Send state 1 takes the default case of the first switch, Manual control 0 no case of the second.
		assertPlan(device, List.of(32), List.of());

		set(device, sendState, 2);
		assertPlan(device, List.of(30, 31), List.of());

		// A comparison: the nested switch takes its default case with Manual control 0.
		set(device, sendState, 3);
		assertPlan(device, List.of(41), List.of());

		set(device, manual, 2);
		assertPlan(device, List.of(40), List.of(20));

		// The case of the nested switch, but no case of the second switch.
		set(device, manual, 1);
		assertPlan(device, List.of(40), List.of());

		set(device, sendState, null);
		set(device, manual, null);
		assertPlan(device, List.of(32), List.of());
	}

	/**
	 * Checks the steps of the full download into the given device: after the comparison of the hardware
	 * type the delays of the first switch, before the restart those of the second.
	 */
	private static void assertPlan(TLObject device, List<Integer> first, List<Integer> second) {
		DownloadPlan plan = DownloadPlanner.plan(device, DownloadPlan.Kind.FULL);
		assertEquals(plan.dump(), List.of(), plan.getProblems());
		List<String> expected = new ArrayList<>();
		expected.add("Connect");
		expected.add("CompareProp");
		first.forEach(ms -> expected.add("Delay"));
		expected.addAll(LOAD);
		second.forEach(ms -> expected.add("Delay"));
		expected.add("Restart");
		expected.add("Disconnect");
		List<String> numbered = new ArrayList<>();
		for (int n = 0; n < expected.size(); n++) {
			numbered.add("#" + (n + 1) + " " + expected.get(n));
		}
		assertEquals(plan.dump(), numbered, steps(plan));
		List<Integer> delays = new ArrayList<>(first);
		delays.addAll(second);
		assertEquals(plan.dump(), delays, plan.getOperations().stream()
			.filter(Operation.Delay.class::isInstance).map(o -> ((Operation.Delay) o).milliseconds()).toList());
	}

	/**
	 * A program an earlier import left without its switches (and without a revision of its load procedures) is
	 * completed by the next import of its file: its load procedures are read again, once. Importing the
	 * complete program again adds no step and no case.
	 */
	private static void checkCompletion(byte[] original, List<TLObject> projects, Program program,
			List<String> structure, int allSteps, int allCases) throws Exception {
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			for (LoadProcedure procedure : program.getLoadProcedures()) {
				for (LoadStep step : new ArrayList<>(procedure.getSteps())) {
					if (LoadProcedures.isSwitch(step)) {
						step.tDelete();
					}
				}
			}
			program.setLoadProceduresRead(null);
			tx.commit();
		}
		assertFalse(structure(program).stream().anyMatch(s -> s.startsWith("Switch")));
		int steps = instances("ehome.operational:LoadStep").size();
		Importer importer = TestRoundTrip.importArchive(original, projects);
		assertEquals(List.of(), problems(importer));
		assertEquals(Integer.valueOf(Program.LOAD_PROCEDURES_REVISION), program.getLoadProceduresRead());
		assertEquals(structure, structure(program));
		assertEquals(1, importer.getMessages().stream().filter(m -> m.getMessage().toString()
			.contains("INFO_LOAD_PROCEDURES_COMPLETED__PROGRAM")).count());
		assertEquals(steps + 9, instances("ehome.operational:LoadStep").size());

		assertEquals(allSteps, instances("ehome.operational:LoadStep").size());
		assertEquals(allCases, instances("ehome.operational:LoadCase").size());

		// Completed: the next import reads nothing again and adds no step and no case.
		Importer again = TestRoundTrip.importArchive(original, projects);
		assertEquals(List.of(), problems(again));
		assertEquals(0, again.getMessages().stream().filter(m -> m.getMessage().toString()
			.contains("INFO_LOAD_PROCEDURES_COMPLETED__PROGRAM")).count());
		assertEquals(allSteps, instances("ehome.operational:LoadStep").size());
		assertEquals(allCases, instances("ehome.operational:LoadCase").size());
		assertEquals(structure, structure(program));
	}

	/**
	 * The element <code>LoadProcedures</code> of the program file of the fixture's program in the given
	 * archive.
	 */
	private static Element loadProcedures(byte[] archive) throws Exception {
		DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
		factory.setNamespaceAware(true);
		Document document = factory.newDocumentBuilder().parse(
			new ByteArrayInputStream(KnxprojDiff.unzip(archive).get("M-0083/" + PROGRAM + ".xml")));
		NodeList found = document.getElementsByTagNameNS("*", "LoadProcedures");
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
	 * The steps of the program's load procedures, a switch with its cases indented.
	 */
	private static List<String> structure(Program program) {
		List<String> result = new ArrayList<>();
		for (LoadProcedure procedure : program.getLoadProcedures()) {
			structure(result, "", procedure.getSteps());
		}
		return result;
	}

	private static void structure(List<String> result, String indent, List<? extends LoadStep> steps) {
		for (LoadStep step : steps) {
			String kind = step.getKind().getName();
			if (LoadProcedures.isSwitch(step)) {
				result.add(indent + kind + " " + step.getInput().getExtId());
				for (LoadCase alternative : step.getCases()) {
					result.add(indent + "  " + (alternative.getIsDefault() ? "default" : "when " + alternative.getPattern()));
					structure(result, indent + "    ", alternative.getSteps());
				}
			} else {
				result.add(indent + kind + (step.getMilliseconds() != null ? " " + step.getMilliseconds() : ""));
			}
		}
	}

	/**
	 * The steps of the procedure the plan performs, in their order, without their load state machine's
	 * label where none is given.
	 */
	private static List<String> steps(DownloadPlan plan) {
		LinkedHashSet<String> result = new LinkedHashSet<>();
		for (Operation operation : plan.getOperations()) {
			if (!operation.step().isEmpty()) {
				result.add(operation.step());
			}
		}
		return new ArrayList<>(result);
	}

	/**
	 * The warnings and errors of the import, apart from those about the master data.
	 */
	private static List<String> problems(Importer importer) {
		return TestEtsImport.withoutMasterData(importer.getMessages()).stream()
			.filter(m -> m.getLevel() == Level.WARN || m.getLevel() == Level.ERROR || m.getLevel() == Level.FATAL)
			.map(m -> Resources.getInstance(Locale.ENGLISH).getString(m.getMessage())).toList();
	}

	public static Test suite() {
		return KBSetup.getSingleKBTest(ServiceTestSetup.createSetup(TestLoadSwitches.class,
			ModelService.Module.INSTANCE, LabelProviderService.Module.INSTANCE, PersonManager.Module.INSTANCE));
	}

}
