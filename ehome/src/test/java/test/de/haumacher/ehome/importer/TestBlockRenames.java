/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package test.de.haumacher.ehome.importer;

import static test.de.haumacher.ehome.importer.TestChannelsAndRenames.collectRenames;
import static test.de.haumacher.ehome.importer.TestChannelsAndRenames.device;
import static test.de.haumacher.ehome.importer.TestChannelsAndRenames.inLocale;
import static test.de.haumacher.ehome.importer.TestChannelsAndRenames.tree;
import static test.de.haumacher.ehome.importer.TestChannelsAndRenames.view;
import static test.de.haumacher.ehome.importer.TestEtsImport.instances;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
import de.haumacher.ehome.model.core.Externalized;
import de.haumacher.ehome.model.operational.ParameterGroup;
import de.haumacher.ehome.model.operational.ParameterView;
import de.haumacher.ehome.model.operational.Program;
import de.haumacher.ehome.model.operational.Rename;
import de.haumacher.ehome.programming.DeviceConfiguration;
import de.haumacher.ehome.programming.DeviceSettings;

/**
 * Renamed parameter blocks in the form of project schema 11 (<code>ParameterBlockRename</code>,
 * haumacher/ehome #233), with the artificial fixture <code>src/test/fixtures/TestBlockRename.knxproj</code>
 * (see <code>make-fixtures.py</code>): a rename in a case of a switch inside a channel's block and one in a
 * case of a switch directly in the dynamic part.
 *
 * <p>
 * The import reads them as the renames of ETS 6 (<code>Rename</code>, haumacher/ehome #122,
 * {@link TestChannelsAndRenames}): the target block and the text in both languages, with no warning. The
 * editor of a device titles the block with the text of the rename of the case taken. The
 * <code>.knxproj</code> export (schema 11) writes them back as <code>ParameterBlockRename</code>, so the
 * round trip of the fixture loses nothing (<code>doc/knx/not-modeled.txt</code>), and importing the export
 * again adds no rename to the program.
 * </p>
 *
 * <p>
 * Runs in the database shared with the other tests and deletes its projects again; the program of the
 * fixture stays.
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestBlockRenames extends BasicTestCase {

	private static final String FIXTURE = "src/test/fixtures/TestBlockRename.knxproj";

	private static final String PROGRAM = "M-0008_A-FFA5-01-0000";

	private static final String P = PROGRAM + "_";

	private static final Pattern RENAME = Pattern.compile("<ParameterBlockRename [^>]*>");

	public void testBlockRenames() throws Exception {
		byte[] original = Files.readAllBytes(Path.of(FIXTURE));
		List<TLObject> projects = new ArrayList<>();
		try {
			Importer importer = TestRoundTrip.importArchive(original, projects);
			assertEquals(List.of(), messages(importer));

			assertEquals(List.of(
				P + "PR-1 " + P + "PB-2 LED 2 (oben rechts) / LED 2 (top right)",
				P + "PR-2 " + P + "PB-3 Reserve (frei) / Spare (free)"), renames());

			TLObject renamed = device(projects, 1);
			assertEquals(List.of("1: Kanal A", "  Allgemein", "  LED 2 (oben rechts)", "2: Kanal B",
				"  Reserve (frei)"), tree(renamed, Locale.GERMAN));
			assertEquals(List.of("1: Channel A", "  Allgemein", "  LED 2 (top right)", "2: Kanal B",
				"  Spare (free)"), tree(renamed, Locale.ENGLISH));

			// The title follows the case of the parameter.
			TLObject plain = device(projects, 2);
			List<String> defaults = List.of("1: Kanal A", "  Allgemein", "  LED 2", "2: Kanal B", "  Reserve");
			assertEquals(defaults, tree(plain, Locale.GERMAN));
			assertNull(rename(plain, P + "PB-2"));
			ParameterView function = view(plain, P + "P-1_R-1");
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				DeviceSettings.setValue(plain, function, Long.valueOf(1));
				tx.commit();
			}
			assertEquals("LED 2 (oben rechts)", rename(plain, P + "PB-2"));
			assertEquals(List.of("1: Kanal A", "  Allgemein", "  LED 2 (oben rechts)", "2: Kanal B",
				"  Reserve (frei)"), tree(plain, Locale.GERMAN));
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				DeviceSettings.setValue(plain, function, null);
				tx.commit();
			}
			assertNull(rename(plain, P + "PB-2"));
			assertEquals(defaults, tree(plain, Locale.GERMAN));

			// The export writes the renames of schema 11, the round trip loses nothing.
			byte[] exported = TestRoundTrip.export(renamed.tContainer().tContainer().tContainer());
			String program = new String(KnxprojDiff.unzip(exported).get("M-0008/" + PROGRAM + ".xml"),
				StandardCharsets.UTF_8);
			List<String> written = new ArrayList<>();
			Matcher matcher = RENAME.matcher(program);
			while (matcher.find()) {
				written.add(matcher.group());
			}
			assertEquals(List.of(
				"<ParameterBlockRename Id=\"" + P + "PR-1\" RefId=\"" + P + "PB-2\" Text=\"LED 2 (oben rechts)\" />",
				"<ParameterBlockRename Id=\"" + P + "PR-2\" RefId=\"" + P + "PB-3\" Text=\"Reserve (frei)\" />"),
				written);
			// The fixture leaves out what the samples write (the options of the program, the load states of a
			// device), so only the differences of the renames count.
			List<String> differences = TestRoundTrip.diff(original, exported).stream().map(Object::toString)
				.filter(d -> d.contains("ParameterBlockRename")).toList();
			assertEquals(List.of(), differences);

			// Importing the export again adds no rename.
			Importer again = TestRoundTrip.importArchive(exported, projects);
			assertEquals(List.of(), messages(again));
			assertEquals(2, projects.size());
			assertEquals(2, renames().size());
			assertEquals(List.of("1: Channel A", "  Allgemein", "  LED 2 (top right)", "2: Kanal B",
				"  Spare (free)"), tree(device(List.of(projects.get(1)), 1), Locale.ENGLISH));
		} finally {
			SharedData.deleteProjects(projects);
		}
	}

	/**
	 * The renames of the fixture's program: ID, target, German and English text.
	 */
	private static List<String> renames() {
		List<Program> programs = instances("ehome.operational:Program").stream().map(Program.class::cast)
			.filter(p -> PROGRAM.equals(p.getExtId())).toList();
		assertEquals(1, programs.size());
		List<Rename> renames = new ArrayList<>();
		collectRenames(programs.get(0), renames);
		List<String> result = new ArrayList<>();
		for (Rename rename : renames) {
			assertTrue(rename.getTarget() instanceof ParameterGroup);
			result.add(rename.getExtId() + " " + ((Externalized) rename.getTarget()).getExtId() + " "
				+ Resources.getInstance(Locale.GERMAN).getString(rename.getText()) + " / "
				+ Resources.getInstance(Locale.ENGLISH).getString(rename.getText()));
		}
		return result.stream().sorted().toList();
	}

	/**
	 * The German title the editor of the given device gives the block with the given ID in place of its
	 * own, <code>null</code> for none.
	 */
	private static String rename(TLObject device, String block) {
		return inLocale(Locale.GERMAN, () -> {
			DeviceConfiguration configuration = new DeviceConfiguration(device);
			TLObject target = instances("ehome.operational:ParameterGroup").stream()
				.filter(g -> block.equals(((ParameterGroup) g).getExtId())).findFirst().orElseThrow();
			ResKey text = configuration.getRename(target);
			return text == null ? null : Resources.getInstance().getString(text);
		});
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
		return KBSetup.getSingleKBTest(ServiceTestSetup.createSetup(TestBlockRenames.class,
			ModelService.Module.INSTANCE, LabelProviderService.Module.INSTANCE, PersonManager.Module.INSTANCE));
	}

}
