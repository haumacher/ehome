/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package test.de.haumacher.ehome.importer;

import static test.de.haumacher.ehome.importer.TestChannelsAndRenames.device;
import static test.de.haumacher.ehome.importer.TestChannelsAndRenames.inLocale;
import static test.de.haumacher.ehome.importer.TestChannelsAndRenames.view;
import static test.de.haumacher.ehome.importer.TestEtsImport.instances;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;
import test.com.top_logic.basic.module.ServiceTestSetup;
import test.com.top_logic.knowledge.KBSetup;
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
import de.haumacher.ehome.model.operational.ParameterType;
import de.haumacher.ehome.model.operational.ParameterView;
import de.haumacher.ehome.model.operational.Program;
import de.haumacher.ehome.model.operational.ProgramMessage;
import de.haumacher.ehome.model.operational.TextType;
import de.haumacher.ehome.programming.DeviceSettings;
import de.haumacher.ehome.programming.DownloadImage;
import de.haumacher.ehome.programming.download.DownloadPlan;
import de.haumacher.ehome.programming.download.DownloadPlanner;

/**
 * The patterns of text parameters and the validation messages of parameter types (ETS: <code>TypeText@Pattern</code>,
 * <code>ParameterType@ValidationErrorRef</code>, haumacher/ehome #235), with the artificial fixture
 * <code>src/test/fixtures/TestTextPatterns.knxproj</code> (see <code>make-fixtures.py</code>): a text of 8 characters
 * with the pattern "." and a message (as MDT's and Theben's DALI gateways write it), a code with an anchored pattern
 * and a message, a color with MDT's pattern carrying an inline comment of .NET and no message, and a number with a
 * message.
 *
 * <p>
 * The import reads the patterns and the references to the program's messages, with no warning. The editor of a device
 * refuses a value its type forbids with the program's message in the reader's language, without one with E-Home's
 * reason; the empty text too, where the pattern refuses it. A download refuses a stored value its type forbids,
 * naming the parameter and the message. The <code>.knxproj</code> export writes the references back, and importing
 * the export adds nothing. A program an earlier import read without them gets them from the next import of its
 * file, once.
 * </p>
 *
 * <p>
 * Runs in the database shared with the other tests and deletes its projects again; the program of the fixture stays.
 * Five imports of the fixture.
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestTextPatterns extends BasicTestCase {

	private static final String FIXTURE = "src/test/fixtures/TestTextPatterns.knxproj";

	private static final String PROGRAM = "M-0008_A-FFA7-01-0000";

	private static final String P = PROGRAM + "_";

	/** The key of the report of a completion of the load procedures and messages of a program. */
	private static final String COMPLETED = "INFO_LOAD_PROCEDURES_COMPLETED__PROGRAM";

	private static final String CODE_DE = "Der Code besteht aus sechs Großbuchstaben oder Ziffern.";

	private static final String CODE_EN = "The code consists of six capital letters or digits.";

	/** The parameter types of the fixture's program as {@link #types()} describes them. */
	private static final List<String> TYPES = List.of(
		"PT-Code pattern=^[A-Z0-9]{6}$ message=M-2",
		"PT-Farbe pattern=^#[0-9a-fA-F]{6}$(?# TypeColor:RGB) message=-",
		"PT-Name pattern=. message=M-1",
		"PT-Stufe message=M-3");

	private static final List<String> MESSAGES = List.of(
		"M-1 Name_leer de=Der Name darf nicht leer sein! en=The name must not be empty!",
		"M-2 Code_ungueltig de=" + CODE_DE + " en=" + CODE_EN,
		"M-3 Stufe_ungueltig de=Die Stufe liegt zwischen 1 und 10. en=The level lies between 1 and 10.");

	public void testTextPatterns() throws Exception {
		byte[] original = Files.readAllBytes(Path.of(FIXTURE));
		List<TLObject> projects = new ArrayList<>();
		try {
			Importer importer = TestRoundTrip.importArchive(original, projects);
			assertEquals(List.of(), messages(importer));
			assertEquals(TYPES, types());
			assertEquals(MESSAGES, programMessages());
			assertEquals(Integer.valueOf(Program.LOAD_PROCEDURES_REVISION), program().getLoadProceduresRead());

			checkEditor(projects);
			checkDownload(projects);

			// The export writes the references as ETS 5 and 6 write them, the round trip loses nothing of them.
			byte[] exported = TestRoundTrip.export(projects.get(0));
			String program = new String(KnxprojDiff.unzip(exported).get("M-0008/" + PROGRAM + ".xml"),
				StandardCharsets.UTF_8);
			assertTrue(program, program.contains("<ParameterType Id=\"" + P + "PT-Name\" Name=\"Name\" ValidationErrorRef=\""
				+ P + "M-1\">"));
			assertTrue(program, program.contains("<TypeText SizeInBit=\"64\" Pattern=\".\" />"));
			assertTrue(program, program.contains("<ParameterType Id=\"" + P + "PT-Farbe\" Name=\"Farbe\">"));
			List<String> differences = TestRoundTrip.diff(original, exported).stream().map(Object::toString)
				.filter(d -> d.contains("ValidationErrorRef") || d.contains("Pattern") || d.contains("Message"))
				.toList();
			assertEquals(List.of(), differences);

			// Importing the export again adds nothing to the program.
			Importer again = TestRoundTrip.importArchive(exported, projects);
			assertEquals(List.of(), messages(again));
			assertTrue(again.getCreated("ehome.operational:Program").isEmpty());
			assertTrue(again.getCreated("ehome.operational:ProgramMessage").isEmpty());
			assertEquals(TYPES, types());

			// A program an earlier import read without the messages of its types (the revision of the load procedures
			// before haumacher/ehome #235): the next import of its file reads them, once.
			SharedData.deleteProjects(projects);
			projects.clear();
			checkCompletion(original, projects);
		} finally {
			SharedData.deleteProjects(projects);
		}
	}

	/**
	 * The editor refuses what the type forbids, with the program's message in the reader's language, and takes what
	 * it admits.
	 */
	private static void checkEditor(List<TLObject> projects) {
		TLObject device = device(projects, 1);
		ParameterView name = view(device, P + "P-1_R-1");
		ParameterView code = view(device, P + "P-2_R-1");
		ParameterView color = view(device, P + "P-3_R-1");
		ParameterView level = view(device, P + "P-4_R-1");
		assertEquals("Küche", DeviceSettings.effectiveValue(device, name));
		assertEquals("XYZ789", DeviceSettings.effectiveValue(device, code));

		// The code must be six capital letters or digits: the message of the program in both languages.
		assertRefused(device, code, "abc", CODE_DE, CODE_EN);
		assertRefused(device, code, "ABC1234", "Es sind höchstens 6 Zeichen zulässig.", "At most 6 characters are allowed.");
		assertRefused(device, code, "AB-123", CODE_DE, CODE_EN);
		assertEquals("XYZ789", DeviceSettings.effectiveValue(device, code));
		assertApplied(device, code, "QWE456");

		// The pattern "." refuses only the empty text, which otherwise stands for the default.
		assertRefused(device, name, "", "Der Name darf nicht leer sein!", "The name must not be empty!");
		assertEquals("Küche", DeviceSettings.effectiveValue(device, name));
		assertApplied(device, name, "X");
		assertApplied(device, name, "Bad oben");
		// The default is still taken back.
		assertApplied(device, name, null);
		assertEquals("Haus", DeviceSettings.effectiveValue(device, name));

		// A pattern without message: E-Home's reason, naming the pattern; the comment of .NET is no part of the match.
		String pattern = "^#[0-9a-fA-F]{6}$(?# TypeColor:RGB)";
		assertRefused(device, color, "rot",
			"Der Text „rot“ passt nicht zum Muster " + pattern + " des Parameters.",
			"The text \"rot\" does not match the pattern " + pattern + " of the parameter.");
		assertRefused(device, color, "#00ff0g", "Der Text „#00ff0g“ passt nicht zum Muster " + pattern + " des Parameters.",
			"The text \"#00ff0g\" does not match the pattern " + pattern + " of the parameter.");
		assertApplied(device, color, "#00ff00");

		// The message of a number type replaces E-Home's reason for a value outside its range.
		assertRefused(device, level, Long.valueOf(11), "Die Stufe liegt zwischen 1 und 10.", "The level lies between 1 and 10.");
		assertRefused(device, level, Long.valueOf(0), "Die Stufe liegt zwischen 1 und 10.", "The level lies between 1 and 10.");
		assertApplied(device, level, Long.valueOf(10));
		assertEquals(Long.valueOf(10), DeviceSettings.effectiveValue(device, level));
	}

	private static void assertRefused(TLObject device, ParameterView view, Object value, String german, String english) {
		Object before = DeviceSettings.effectiveValue(device, view);
		ResKey refusal;
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			refusal = DeviceSettings.applyValue(device, view, value);
			tx.commit();
		}
		assertNotNull("Not refused: " + value, refusal);
		assertEquals(german, Resources.getInstance(Locale.GERMAN).getString(refusal));
		assertEquals(english, Resources.getInstance(Locale.ENGLISH).getString(refusal));
		assertEquals(before, DeviceSettings.effectiveValue(device, view));
	}

	private static void assertApplied(TLObject device, ParameterView view, Object value) {
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			ResKey refusal = DeviceSettings.applyValue(device, view, value);
			assertNull(refusal == null ? null : Resources.getInstance(Locale.ENGLISH).getString(refusal), refusal);
			tx.commit();
		}
		if (value != null) {
			assertEquals(value, DeviceSettings.effectiveValue(device, view));
		}
	}

	/**
	 * A download refuses the stored value its type forbids (the code "abc" an ETS project gave the second device),
	 * naming the parameter and the program's message; the first device's values are downloaded.
	 */
	private static void checkDownload(List<TLObject> projects) {
		TLObject valid = device(projects, 1);
		assertEquals(List.of(), problems(DownloadImage.compute(valid).getProblems(), Locale.ENGLISH));

		TLObject invalid = device(projects, 2);
		assertEquals("abc", DeviceSettings.effectiveValue(invalid, view(invalid, P + "P-2_R-1")));
		String english = "Parameter Code (" + P + "P-2): " + CODE_EN;
		assertEquals(List.of(english), problems(DownloadImage.compute(invalid).getProblems(), Locale.ENGLISH));
		assertEquals(List.of("Parameter Code (" + P + "P-2): " + CODE_DE),
			problems(DownloadImage.compute(invalid).getProblems(), Locale.GERMAN));
		DownloadPlan plan = inLocale(Locale.ENGLISH, () -> DownloadPlanner.plan(invalid, DownloadPlan.Kind.FULL));
		assertEquals(List.of("The download image is incomplete: " + english), problems(plan.getProblems(), Locale.ENGLISH));
	}

	private static List<String> problems(List<ResKey> problems, Locale locale) {
		return problems.stream().map(p -> Resources.getInstance(locale).getString(p)).toList();
	}

	/**
	 * Clears the references of the types to the messages and marks the program as read with the revision before
	 * them, as an import before haumacher/ehome #235 left it; the next import of the file reads them again, once.
	 */
	private static void checkCompletion(byte[] original, List<TLObject> projects) throws Exception {
		Program program = program();
		int messageCount = instances("ehome.operational:ProgramMessage").size();
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			for (ParameterType type : program.getParameterTypes()) {
				type.setValidationMessage(null);
			}
			program.setLoadProceduresRead(Integer.valueOf(3));
			tx.commit();
		}
		assertEquals(List.of("PT-Code pattern=^[A-Z0-9]{6}$ message=-",
			"PT-Farbe pattern=^#[0-9a-fA-F]{6}$(?# TypeColor:RGB) message=-", "PT-Name pattern=. message=-",
			"PT-Stufe message=-"), types());

		Importer completing = TestRoundTrip.importArchive(original, projects);
		assertEquals(List.of(), messages(completing));
		assertEquals(1, completions(completing));
		assertTrue(completing.getCreated("ehome.operational:Program").isEmpty());
		assertEquals(Integer.valueOf(Program.LOAD_PROCEDURES_REVISION), program.getLoadProceduresRead());
		assertEquals(TYPES, types());
		assertEquals(MESSAGES, programMessages());
		assertEquals(messageCount, instances("ehome.operational:ProgramMessage").size());
		checkEditor(projects);

		Importer once = TestRoundTrip.importArchive(original, projects);
		assertEquals(0, completions(once));
		assertEquals(TYPES, types());
		assertEquals(messageCount, instances("ehome.operational:ProgramMessage").size());

		// A later revision reads the messages again while the types refer to them: the references follow the
		// messages read again.
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			program.setLoadProceduresRead(Integer.valueOf(3));
			tx.commit();
		}
		Importer later = TestRoundTrip.importArchive(original, projects);
		assertEquals(List.of(), messages(later));
		assertEquals(1, completions(later));
		assertEquals(TYPES, types());
		assertEquals(MESSAGES, programMessages());
		assertEquals(messageCount, instances("ehome.operational:ProgramMessage").size());
	}

	/**
	 * The number of completions of the load procedures and messages of the fixture's program the import reports.
	 */
	private static long completions(Importer importer) {
		return importer.getMessages().stream().filter(m -> m.getLevel() == Level.INFO)
			.map(m -> String.valueOf(m.getMessage()))
			.filter(m -> m.contains(COMPLETED) && m.contains(PROGRAM)).count();
	}

	/**
	 * The parameter types of the fixture's program: ID, the pattern of a text type and the ID of the message.
	 */
	private static List<String> types() {
		List<String> result = new ArrayList<>();
		for (ParameterType type : program().getParameterTypes()) {
			ProgramMessage message = type.getValidationMessage();
			result.add(type.getExtId().substring(P.length())
				+ (type instanceof TextType text ? " pattern=" + text.getPattern() : "")
				+ " message=" + (message == null ? "-" : message.getExtId().substring(P.length())));
		}
		result.sort(null);
		return result;
	}

	/**
	 * The messages of the program: ID, name, German and English text.
	 */
	private static List<String> programMessages() {
		List<String> result = new ArrayList<>();
		for (ProgramMessage message : program().getMessages()) {
			result.add(message.getExtId().substring(P.length()) + " " + message.getName() + " de="
				+ Resources.getInstance(Locale.GERMAN).getString(message.getText()) + " en="
				+ Resources.getInstance(Locale.ENGLISH).getString(message.getText()));
		}
		return result;
	}

	private static Program program() {
		List<Program> programs = instances("ehome.operational:Program").stream().map(Program.class::cast)
			.filter(p -> PROGRAM.equals(p.getExtId())).toList();
		assertEquals(1, programs.size());
		return programs.get(0);
	}

	/**
	 * The warnings and errors of the import, apart from those about the master data.
	 */
	private static List<String> messages(Importer importer) {
		return TestEtsImport.withoutMasterData(importer.getMessages()).stream()
			.filter(m -> m.getLevel() == Level.WARN || m.getLevel() == Level.ERROR || m.getLevel() == Level.FATAL)
			.map(m -> Resources.getInstance().getString((ResKey) m.getMessage())).toList();
	}

	public static Test suite() {
		return KBSetup.getSingleKBTest(ServiceTestSetup.createSetup(TestTextPatterns.class,
			ModelService.Module.INSTANCE, LabelProviderService.Module.INSTANCE, PersonManager.Module.INSTANCE));
	}

}
