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
import java.util.Map;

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

import de.haumacher.ehome.importer.I18NConstants;
import de.haumacher.ehome.importer.Importer;
import de.haumacher.ehome.model.core.Externalized;
import de.haumacher.ehome.knx.ProgramPages;
import de.haumacher.ehome.model.operational.Case;
import de.haumacher.ehome.model.operational.CellPlacement;
import de.haumacher.ehome.model.operational.ConfigFragment;
import de.haumacher.ehome.model.operational.EhomeOperationalFactory;
import de.haumacher.ehome.model.operational.Option;
import de.haumacher.ehome.model.operational.ParameterGroup;
import de.haumacher.ehome.model.operational.ParameterView;
import de.haumacher.ehome.model.operational.Program;
import de.haumacher.ehome.model.operational.Rename;
import de.haumacher.ehome.model.operational.Separator;
import de.haumacher.ehome.model.operational.SharedPlacement;
import de.haumacher.ehome.model.operational.Switch;
import de.haumacher.ehome.model.operational.TableColumn;
import de.haumacher.ehome.model.operational.TableRow;
import de.haumacher.ehome.programming.DeviceConfiguration;
import de.haumacher.ehome.programming.DeviceSettings;
import de.haumacher.ehome.programming.DeviceTable;
import de.haumacher.ehome.programming.DeviceTexts;

/**
 * Parameter blocks laid out as tables (ETS: <code>ParameterBlock@Layout</code>, <code>Rows</code>,
 * <code>Columns</code> and the <code>Cell</code> of a placement, haumacher/ehome #232), separators, blocks in the cells
 * of a grid and blocks shown within their page (<code>ParameterSeparator</code>, <code>Inline</code>, #239, the
 * second program of the fixture, see {@link #testSeparatorsAndEmbeddedBlocks()}), with the artificial fixture
 * <code>src/test/fixtures/TestTableLayout.knxproj</code> (see <code>make-fixtures.py</code>): a table of two rows and
 * three columns with translated headers and widths, an empty cell and a cell whose parameter a switch places (twice,
 * the second time as a further place of the same reference), a parameter of the block without a cell, and a grid
 * without headers.
 *
 * <p>
 * The import reads the layout, the rows and columns with their texts in both languages and the cell of each place,
 * with no warning. The editor of a device shows the block as a table: the parameters in their cells, the cell of the
 * switched parameter empty while its case is not taken, the parameter without a cell outside the table. The
 * <code>.knxproj</code> export writes the layout back, and importing the export adds nothing to the program. A
 * program an earlier import read without its layouts gets them from the next import of its file, once.
 * </p>
 *
 * <p>
 * Runs in the database shared with the other tests and deletes its projects again; the program of the fixture
 * stays. Eight imports of the fixture.
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestTableLayout extends BasicTestCase {

	private static final String FIXTURE = "src/test/fixtures/TestTableLayout.knxproj";

	private static final String PROGRAM = "M-0008_A-FFA6-01-0000";

	private static final String P = PROGRAM + "_";

	/** The second program of the fixture: separators, grids and inline blocks (haumacher/ehome #239). */
	private static final String GRID_PROGRAM = "M-0008_A-FFA8-01-0000";

	private static final String G = GRID_PROGRAM + "_";

	/** The layout of the fixture's program as {@link #layout()} describes it. */
	private static final List<String> LAYOUT = List.of(
		"PB-1 Table inline",
		"  row PB-1_R-1 Zeit1 Zeit 1 / Time 1",
		"  row PB-1_R-2 Zeit2 Zeit 2 / Time 2",
		"  column PB-1_C-1 Montag Mo / Mon 20%",
		"  column PB-1_C-2 Dienstag Di / Tue 20%",
		"  column PB-1_C-3 Stunde Stunde / Hour 60%",
		"  P-1_R-1",
		"  P-2_R-1 1,1",
		"  P-3_R-1 1,2",
		"  P-4_R-1 1,3",
		"  P-5_R-1 2,1",
		"  P-6_R-1 2,3",
		"  shared P-6_R-1 2,3",
		"PB-2 Grid inline",
		"  row PB-2_R-1 Zeile - / -",
		"  column PB-2_C-1 Links - / - 50%",
		"  column PB-2_C-2 Rechts - / - 50%",
		"  P-7_R-1 1,1",
		"  P-8_R-1 1,2");

	public void testTableLayout() throws Exception {
		byte[] original = Files.readAllBytes(Path.of(FIXTURE));
		List<TLObject> projects = new ArrayList<>();
		try {
			Importer importer = TestRoundTrip.importArchive(original, projects);
			assertEquals(List.of(), messages(importer));
			assertEquals(LAYOUT, layout());

			checkEditor(projects);

			// The export writes the layout as ETS 5 and 6 write it, the round trip loses nothing of it.
			TLObject project = projects.get(0);
			byte[] exported = TestRoundTrip.export(project);
			String program = new String(KnxprojDiff.unzip(exported).get("M-0008/" + PROGRAM + ".xml"),
				StandardCharsets.UTF_8);
			assertTrue(program, program.contains("<Row Id=\"" + P + "PB-1_R-1\" Name=\"Zeit1\" Text=\"Zeit 1\" />"));
			assertTrue(program, program.contains("<Column Id=\"" + P + "PB-1_C-3\" Name=\"Stunde\" Text=\"Stunde\" Width=\"60%\" />"));
			assertTrue(program, program.contains("<ParameterRefRef RefId=\"" + P + "P-6_R-1\" Cell=\"2,3\" />"));
			assertTrue(program, program.contains("Layout=\"Grid\""));
			List<String> differences = TestRoundTrip.diff(original, exported).stream().map(Object::toString)
				.filter(d -> d.contains("Row") || d.contains("Column") || d.contains("Cell") || d.contains("Layout"))
				.toList();
			assertEquals(List.of(), differences);

			// Importing the export again adds nothing to the program.
			Importer again = TestRoundTrip.importArchive(exported, projects);
			assertEquals(List.of(), messages(again));
			assertTrue(again.getCreated("ehome.operational:Program").isEmpty());
			assertTrue(again.getCreated("ehome.operational:TableRow").isEmpty());
			assertTrue(again.getCreated("ehome.operational:TableColumn").isEmpty());
			assertEquals(LAYOUT, layout());

			// A program an earlier import left without its layouts (before haumacher/ehome #232): the next import of
			// its file adds them, once.
			SharedData.deleteProjects(projects);
			projects.clear();
			forgetLayouts();
			assertEquals(List.of("PB-1", "  P-1_R-1", "  P-2_R-1", "  P-3_R-1", "  P-4_R-1", "  P-5_R-1", "  P-6_R-1",
				"  shared P-6_R-1", "PB-2", "  P-7_R-1", "  P-8_R-1"), layout());
			Importer completing = TestRoundTrip.importArchive(original, projects);
			assertEquals(List.of(), messages(completing));
			String completed = String.valueOf(I18NConstants.INFO_LAYOUTS_COMPLETED__PROGRAM_COUNT.fill(PROGRAM, 2));
			assertTrue(completing.getMessages().stream().anyMatch(
				m -> m.getLevel() == Level.INFO && String.valueOf(m.getMessage()).equals(completed)));
			assertTrue(completing.getCreated("ehome.operational:Program").isEmpty());
			assertEquals(Program.LAYOUT_REVISION, program().layoutRevision());
			assertEquals(LAYOUT, layout());
			checkEditor(projects);
			Importer once = TestRoundTrip.importArchive(original, projects);
			assertTrue(once.getMessages().stream().noneMatch(
				m -> String.valueOf(m.getMessage()).equals(completed)));
			assertEquals(LAYOUT, layout());
		} finally {
			SharedData.deleteProjects(projects);
		}
	}

	/**
	 * Separators, blocks in the cells of a grid and blocks shown within their page (haumacher/ehome #239), with the
	 * second program of the fixture: imported without warnings, shown by the editor at their places (a table in the
	 * cell of a grid, the content of an inline block in its parent page, no node of the tree), written back by the
	 * export, completed for a program an earlier import read without them, once.
	 */
	public void testSeparatorsAndEmbeddedBlocks() throws Exception {
		byte[] original = Files.readAllBytes(Path.of(FIXTURE));
		List<TLObject> projects = new ArrayList<>();
		try {
			Importer importer = TestRoundTrip.importArchive(original, projects);
			assertEquals(List.of(), messages(importer));
			assertEquals(GRID_STRUCTURE, structure());
			assertEquals(Program.LAYOUT_REVISION, grid().layoutRevision());

			checkGridEditor(projects);

			// The export writes the separators and the inline blocks back; the round trip loses nothing of them but
			// the rename of a separator, which schema 11 has no form for.
			byte[] exported = TestRoundTrip.export(projects.get(0));
			String program = new String(KnxprojDiff.unzip(exported).get("M-0008/" + GRID_PROGRAM + ".xml"),
				StandardCharsets.UTF_8);
			assertTrue(program, program.contains("<ParameterSeparator Id=\"" + G + "PS-5\" Text=\"-\" Cell=\"1,2\" />"));
			assertTrue(program, program.contains("<ParameterSeparator Id=\"" + G + "PS-1\" Text=\"Allgemein\" UIHint=\"Headline\" />"));
			assertTrue(program, program.contains("<ParameterSeparator Id=\"" + G + "PS-7\" Text=\"Verborgen\" Access=\"None\" />"));
			assertTrue(program, program.contains("Layout=\"Table\" Cell=\"2,1\" Inline=\"true\""));
			List<String> differences = TestRoundTrip.diff(original, exported).stream().map(Object::toString)
				.filter(d -> d.contains("Separator") || d.contains("Inline") || d.contains("Cell"))
				.toList();
			assertEquals(List.of(), differences);

			// Importing the export again adds nothing.
			Importer again = TestRoundTrip.importArchive(exported, projects);
			assertEquals(List.of(), messages(again));
			assertTrue(again.getCreated("ehome.operational:Separator").isEmpty());
			assertTrue(again.getCreated("ehome.operational:Program").isEmpty());

			// A program an earlier import read with the table layouts only (before haumacher/ehome #239): the next
			// import of its file adds the separators and the inline marks, once, at their places.
			SharedData.deleteProjects(projects);
			projects.clear();
			forgetSeparators();
			assertEquals(1, grid().layoutRevision());
			Importer completing = TestRoundTrip.importArchive(original, projects);
			assertEquals(List.of(), messages(completing));
			String completed =
				String.valueOf(I18NConstants.INFO_DIALOG_COMPLETED__PROGRAM_SEPARATORS_BLOCKS.fill(GRID_PROGRAM, 8, 5));
			assertTrue(completing.getMessages().stream().anyMatch(
				m -> m.getLevel() == Level.INFO && String.valueOf(m.getMessage()).equals(completed)));
			assertEquals(Program.LAYOUT_REVISION, grid().layoutRevision());
			assertEquals(GRID_STRUCTURE, structure());
			checkGridEditor(projects);
			Importer once = TestRoundTrip.importArchive(original, projects);
			assertTrue(once.getMessages().stream().noneMatch(m -> String.valueOf(m.getMessage()).equals(completed)));
			assertTrue(once.getCreated("ehome.operational:Separator").isEmpty());
			assertEquals(GRID_STRUCTURE, structure());
		} finally {
			SharedData.deleteProjects(projects);
		}
	}

	/**
	 * The editor of the device of the second program: the pages of the tree, the items of the pages at their places,
	 * the grid with its separators and the tables in its cells, a separator switched into a cell, the renamed
	 * separator, the entries of a page with those of its inline blocks.
	 */
	private static void checkGridEditor(List<TLObject> projects) throws Exception {
		TLObject device = device(List.of(projects.get(projects.size() - 1)), 3);
		inLocale(Locale.GERMAN, () -> {
			DeviceConfiguration configuration = new DeviceConfiguration(device);
			assertEquals(List.of("CH-1 [PB-1, PB-7]", "PB-1 [PB-8]", "PB-8 []", "PB-7 []"), tree(configuration, device));
			Object groups = page(configuration, device, G + "PB-1");
			Object grid = page(configuration, device, G + "PB-2");
			Object notes = page(configuration, device, G + "PB-5");
			Object subpage = page(configuration, device, G + "PB-8");
			assertTrue(configuration.isEmbedded(grid));
			assertFalse(configuration.isEmbedded(groups));
			assertSame(groups, configuration.getParentPage(subpage));
			assertSame(groups, configuration.getParentPage(notes));
			assertEquals("[PS-1, P-1_R-1, PS-2, PB-2, PB-5, P-8_R-1]", gridIds(configuration.getItems(groups)));
			assertEquals("[P-6_R-1, PS-6]", gridIds(configuration.getItems(notes)));
			assertEquals("[P-1_R-1, P-2_R-1, P-3_R-1, P-4_R-1, P-6_R-1, P-8_R-1]",
				gridIds(configuration.getEntries(groups)));
			assertSame(groups, configuration.getShownItems().get(view(device, G + "P-6_R-1")));
			assertSame(subpage, configuration.getShownItems().get(view(device, G + "P-9_R-1")));
			assertEquals("Allgemein", DeviceTexts.label(device, configuration.getItems(groups).get(0)));
			// The heading of an inline block is its text; one without a text has none (its name is no heading).
			assertNull(DeviceTexts.heading(device, (ParameterGroup) grid));
			assertEquals("Hinweise", DeviceTexts.heading(device, (ParameterGroup) notes));
			assertEquals("Gruppe", DeviceTexts.heading(device, (ParameterGroup) page(configuration, device, G + "PB-3")));
			return null;
		});
		// The grid has no headers; its cells hold the separators and the tables of the blocks in them.
		assertEquals(List.of(": [PS-3] [PS-4]", ": [PB-3] [PB-4]", "outside: []"), gridTable(device, "PB-2"));
		assertEquals(List.of("Gruppe 1: [P-2_R-1]", "Gruppe 2: [P-3_R-1]", "outside: []"), gridTable(device, "PB-3"));
		assertEquals(List.of("Gerät 1: [P-4_R-1] [PS-5]", "outside: []"), gridTable(device, "PB-4"));
		assertEquals("[Aktiv, Wert] [Gerät 1]", headers(device, G + "PB-4", Locale.GERMAN));
		assertEquals("[Active, Value] [Device 1]", headers(device, G + "PB-4", Locale.ENGLISH));

		// Modus Ein: the parameter takes the cell of the separator, the inline block without text appears at its place
		// in the page, the rename gives the separator its other text.
		ParameterView mode = view(device, G + "P-1_R-1");
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			DeviceSettings.setValue(device, mode, Long.valueOf(1));
			tx.commit();
		}
		try {
			assertEquals(List.of("Gerät 1: [P-4_R-1] [P-5_R-1]", "outside: []"), gridTable(device, "PB-4"));
			inLocale(Locale.GERMAN, () -> {
				DeviceConfiguration configuration = new DeviceConfiguration(device);
				Object groups = page(configuration, device, G + "PB-1");
				assertEquals("[PS-1, P-1_R-1, PS-2, PB-2, PB-5, PB-6, P-8_R-1]", gridIds(configuration.getItems(groups)));
				assertEquals("[P-1_R-1, P-2_R-1, P-3_R-1, P-4_R-1, P-5_R-1, P-6_R-1, P-7_R-1, P-8_R-1]",
					gridIds(configuration.getEntries(groups)));
				assertEquals("Allgemein (Ein)", DeviceTexts.label(device, configuration.getItems(groups).get(0)));
				return null;
			});
			inLocale(Locale.ENGLISH, () -> {
				DeviceConfiguration configuration = new DeviceConfiguration(device);
				Object groups = page(configuration, device, G + "PB-1");
				assertEquals("General (on)", DeviceTexts.label(device, configuration.getItems(groups).get(0)));
				return null;
			});
		} finally {
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
				DeviceSettings.setValue(device, mode, null);
				tx.commit();
			}
		}

		// The catalog of the program lists the parameters of inline blocks on the page around them.
		List<String> pages = inLocale(Locale.GERMAN,
			() -> new ProgramPages(grid()).getPages().stream().map(ProgramPages.Page::getTitle).toList());
		assertEquals(List.of("1: Leuchten", "1: Leuchten › Gruppen", "1: Leuchten › Gruppen › Unterseite",
			"1: Leuchten › Weitere"), pages);
	}

	/**
	 * The pages of the tree below the given one: per page its ID and the IDs of the pages directly below it.
	 */
	private static List<String> tree(DeviceConfiguration configuration, Object root) {
		List<String> result = new ArrayList<>();
		for (ConfigFragment page : configuration.getPages(root)) {
			treeOf(configuration, page, result);
		}
		return result;
	}

	private static void treeOf(DeviceConfiguration configuration, ConfigFragment page, List<String> result) {
		result.add(((Externalized) page).getExtId().substring(G.length()) + " "
			+ gridIds(new ArrayList<>(configuration.getPages(page))));
		for (ConfigFragment inner : configuration.getPages(page)) {
			treeOf(configuration, inner, result);
		}
	}

	private static String gridIds(List<? extends TLObject> items) {
		return items.stream().map(i -> ((Externalized) i).getExtId().substring(G.length())).toList().toString();
	}

	/**
	 * The table of the given block of the second program as {@link #table(TLObject, String)} gives it.
	 */
	private static List<String> gridTable(TLObject device, String block) {
		return inLocale(Locale.GERMAN, () -> {
			DeviceConfiguration configuration = new DeviceConfiguration(device);
			DeviceConfiguration.PageTable table = configuration.getTable(page(configuration, device, G + block));
			assertNotNull(table);
			List<String> result = new ArrayList<>();
			for (TableRow row : table.rows()) {
				StringBuilder line = new StringBuilder(table.headers() ? text(row.getText()) : "").append(':');
				for (TableColumn column : table.columns()) {
					line.append(' ').append(gridIds(table.cell(row, column)));
				}
				result.add(line.toString());
			}
			result.add("outside: " + gridIds(table.outside()));
			return result;
		});
	}

	/**
	 * The structure of the second program: each element with what #232 and #239 read of it, indented by its depth.
	 */
	private static List<String> structure() {
		List<String> result = new ArrayList<>();
		structure(grid(), "", result);
		return result;
	}

	private static void structure(TLObject fragment, String indent, List<String> result) {
		for (TLObject element : elements(fragment)) {
			String line;
			if (element instanceof Separator separator) {
				line = "separator " + separator.getExtId().substring(G.length())
					+ (separator.getStyle() == null ? "" : " " + separator.getStyle().getName())
					+ (separator.getAccess() == null ? "" : " access " + separator.getAccess().getName()) + cell(separator)
					+ " " + texts(separator.getText());
			} else if (element instanceof ParameterGroup block) {
				line = block.getExtId().substring(G.length())
					+ (block.getLayout() == null ? "" : " " + block.getLayout().getName())
					+ (block.getInline() ? " inline" : "") + cell(block);
			} else if (element instanceof ParameterView view) {
				line = view.getExtId().substring(G.length()) + cell(view);
			} else if (element instanceof Rename rename) {
				line = "rename " + ((Externalized) rename.getTarget()).getExtId().substring(G.length()) + " "
					+ texts(rename.getText());
			} else if (element instanceof Case alternative) {
				line = "case " + alternative.getPattern();
			} else if (element instanceof Externalized externalized && externalized.getExtId() != null) {
				line = externalized.getExtId().substring(G.length());
			} else {
				line = "switch";
			}
			result.add(indent + line);
			structure(element, indent + "  ", result);
		}
	}

	/** The structure of the second program of the fixture as {@link #structure()} describes it. */
	private static final List<String> GRID_STRUCTURE = List.of(
		"CH-1",
		"  PB-1",
		"    separator PS-1 Headline Allgemein / General",
		"    P-1_R-1",
		"    separator PS-2 HorizontalRuler - / -",
		"    PB-2 Grid inline",
		"      separator PS-3 1,1 Gruppen / Groups",
		"      separator PS-4 1,2 Geräte / Devices",
		"      PB-3 Table inline 2,1",
		"        P-2_R-1 1,1",
		"        P-3_R-1 2,1",
		"      PB-4 Table inline 2,2",
		"        P-4_R-1 1,1",
		"        switch",
		"          case 0",
		"            separator PS-5 1,2 - / -",
		"          case 1",
		"            P-5_R-1 1,2",
		"    PB-5 inline",
		"      P-6_R-1",
		"      separator PS-6 Information Nur bei Modus Ein wirksam / Only effective in mode Ein",
		"      separator PS-7 access None Verborgen / Verborgen",
		"      PB-8",
		"        P-9_R-1",
		"    switch",
		"      case 1",
		"        rename PS-1 Allgemein (Ein) / General (on)",
		"        PB-6 inline",
		"          P-7_R-1",
		"    P-8_R-1",
		"  PB-7",
		"    separator PS-8 Error Achtung / Caution");

	/**
	 * Removes what haumacher/ehome #239 reads of the second program (its separators, the inline marks) and records
	 * revision 1 of the reading of its layout, as an import after #232 and before #239 left it.
	 */
	private static void forgetSeparators() {
		Program program = grid();
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			forgetSeparators(program);
			program.setLayoutRevision(Integer.valueOf(1));
			tx.commit();
		}
	}

	private static void forgetSeparators(TLObject fragment) {
		for (TLObject element : new ArrayList<>(elements(fragment))) {
			if (element instanceof Separator separator) {
				// An import before haumacher/ehome #239 left the rename of a separator out with the separator.
				for (Rename rename : new ArrayList<>(separator.getRenames())) {
					rename.tDelete();
				}
				separator.tDelete();
				continue;
			}
			if (element instanceof ParameterGroup block) {
				block.setInline(false);
			}
			forgetSeparators(element);
		}
	}

	private static Program grid() {
		List<Program> programs = instances("ehome.operational:Program").stream().map(Program.class::cast)
			.filter(p -> GRID_PROGRAM.equals(p.getExtId())).toList();
		assertEquals(1, programs.size());
		return programs.get(0);
	}

	/**
	 * The editor of a device shows the block as a table: the device with Modus Ein has "Stunde 2" in its cell, the
	 * device with the defaults has the cell empty until Modus is switched on.
	 */
	private static void checkEditor(List<TLObject> projects) throws Exception {
		TLObject on = device(List.of(projects.get(projects.size() - 1)), 1);
		assertEquals(List.of("Zeit 1: [P-2_R-1] [P-3_R-1] [P-4_R-1]", "Zeit 2: [P-5_R-1] [] [P-6_R-1]",
			"outside: [P-1_R-1]"), table(on, P + "PB-1"));
		assertEquals(List.of(": [P-7_R-1] [P-8_R-1]", "outside: []"), table(on, P + "PB-2"));

		TLObject off = device(List.of(projects.get(projects.size() - 1)), 2);
		assertEquals(List.of("Zeit 1: [P-2_R-1] [P-3_R-1] [P-4_R-1]", "Zeit 2: [P-5_R-1] [] []", "outside: [P-1_R-1]"),
			table(off, P + "PB-1"));

		// The headers in the reader's language; a grid has none.
		assertEquals("[Mo, Di, Stunde] [Zeit 1, Zeit 2]", headers(off, P + "PB-1", Locale.GERMAN));
		assertEquals("[Mon, Tue, Hour] [Time 1, Time 2]", headers(off, P + "PB-1", Locale.ENGLISH));
		assertEquals("[null, null] [null]", headers(off, P + "PB-2", Locale.ENGLISH));

		// Switching Modus on places "Stunde 2" in its cell, switching it off empties the cell again.
		ParameterView mode = view(off, P + "P-1_R-1");
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			DeviceSettings.setValue(off, mode, Long.valueOf(1));
			tx.commit();
		}
		assertEquals(List.of("Zeit 1: [P-2_R-1] [P-3_R-1] [P-4_R-1]", "Zeit 2: [P-5_R-1] [] [P-6_R-1]",
			"outside: [P-1_R-1]"), table(off, P + "PB-1"));
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			DeviceSettings.setValue(off, mode, null);
			tx.commit();
		}
		assertEquals(List.of("Zeit 1: [P-2_R-1] [P-3_R-1] [P-4_R-1]", "Zeit 2: [P-5_R-1] [] []", "outside: [P-1_R-1]"),
			table(off, P + "PB-1"));
	}

	/**
	 * The table the editor shows for the block with the given ID: per row its header and the IDs of the entries in
	 * its cells, then the entries outside the table.
	 */
	private static List<String> table(TLObject device, String block) {
		return inLocale(Locale.GERMAN, () -> {
			DeviceConfiguration configuration = new DeviceConfiguration(device);
			Object page = page(configuration, device, block);
			DeviceConfiguration.PageTable table = configuration.getTable(page);
			assertNotNull(table);
			List<String> result = new ArrayList<>();
			for (TableRow row : table.rows()) {
				StringBuilder line = new StringBuilder(table.headers() ? text(row.getText()) : "").append(':');
				for (TableColumn column : table.columns()) {
					line.append(' ').append(ids(table.cell(row, column)));
				}
				result.add(line.toString());
			}
			result.add("outside: " + ids(table.outside()));
			return result;
		});
	}

	/**
	 * The headers of the columns and rows of the table of the given block as the editor shows them
	 * ({@link DeviceTable}).
	 */
	@SuppressWarnings("unchecked")
	private static String headers(TLObject device, String block, Locale locale) {
		return inLocale(locale, () -> {
			Object page = page(new DeviceConfiguration(device), device, block);
			Map<String, Object> table = DeviceTable.of(device, page);
			List<Object> columns = new ArrayList<>();
			for (Map<String, Object> column : (List<Map<String, Object>>) table.get("columns")) {
				columns.add(column.get("header"));
			}
			List<Object> rows = new ArrayList<>();
			for (Map<String, Object> row : (List<Map<String, Object>>) table.get("rows")) {
				rows.add(row.get("header"));
				assertEquals(columns.size(), ((List<?>) row.get("cells")).size());
			}
			return columns + " " + rows;
		});
	}

	/**
	 * The page or the block shown within a page (haumacher/ehome #239) with the given ID below the given page.
	 */
	static Object page(DeviceConfiguration configuration, Object page, String block) {
		List<Object> children = new ArrayList<>(configuration.getPages(page));
		configuration.getItems(page).stream().filter(ParameterGroup.class::isInstance).forEach(children::add);
		for (Object child : children) {
			if (child instanceof ParameterGroup group && block.equals(group.getExtId())) {
				return child;
			}
			Object found = page(configuration, child, block);
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	private static String ids(List<Option> items) {
		return items.stream().map(i -> ((Externalized) i).getExtId().substring(P.length())).toList().toString();
	}

	/**
	 * The layouts of the fixture's program: per block its layout, its rows and columns (ID, name, German and English
	 * text, width), and the places of parameters in it with their cells, in the order of the structure.
	 */
	private static List<String> layout() {
		List<String> result = new ArrayList<>();
		blocks(program(), result);
		return result;
	}

	private static void blocks(TLObject fragment, List<String> result) {
		for (TLObject element : elements(fragment)) {
			if (element instanceof ParameterGroup block) {
				result.add(block.getExtId().substring(P.length())
					+ (block.getLayout() == null ? "" : " " + block.getLayout().getName()) + (block.getInline() ? " inline" : "")
					+ cell(block));
				for (TableRow row : block.getRows()) {
					result.add("  row " + row.getExtId().substring(P.length()) + " " + row.getName() + " "
						+ texts(row.getText()));
				}
				for (TableColumn column : block.getColumns()) {
					result.add("  column " + column.getExtId().substring(P.length()) + " " + column.getName() + " "
						+ texts(column.getText()) + " " + column.getWidth());
				}
				places(block, result);
			}
			blocks(element, result);
		}
	}

	private static void places(TLObject fragment, List<String> result) {
		for (TLObject element : elements(fragment)) {
			if (element instanceof ParameterView view) {
				result.add("  " + view.getExtId().substring(P.length()) + cell(view));
			} else if (element instanceof SharedPlacement shared) {
				result.add("  shared " + ((Externalized) shared.getPlaced()).getExtId().substring(P.length())
					+ cell(shared));
			} else if (!(element instanceof ParameterGroup)) {
				places(element, result);
			}
		}
	}

	private static List<? extends TLObject> elements(TLObject fragment) {
		if (fragment instanceof ConfigFragment container) {
			return container.getContents();
		}
		if (fragment instanceof Switch choice) {
			return choice.getAlternatives();
		}
		return List.of();
	}

	private static String cell(CellPlacement place) {
		return place.getCellRow() == null ? "" : " " + place.getCellRow() + "," + place.getCellColumn();
	}

	private static String texts(ResKey text) {
		if (text == null) {
			return "- / -";
		}
		return Resources.getInstance(Locale.GERMAN).getString(text) + " / "
			+ Resources.getInstance(Locale.ENGLISH).getString(text);
	}

	private static String text(ResKey text) {
		return text == null ? "" : Resources.getInstance().getString(text);
	}

	/**
	 * Removes the layouts of the fixture's program and its mark of having read them, as an import before
	 * haumacher/ehome #232 left it.
	 */
	private static void forgetLayouts() {
		Program program = program();
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			forget(program);
			program.tUpdate(EhomeOperationalFactory.getLayoutsReadProgramAttr(), null);
			program.setLayoutRevision(null);
			tx.commit();
		}
	}

	private static void forget(TLObject fragment) {
		for (TLObject element : new ArrayList<>(elements(fragment))) {
			if (element instanceof ParameterGroup block) {
				block.setLayout(null);
				block.setInline(false);
				for (TableRow row : new ArrayList<>(block.getRows())) {
					row.tDelete();
				}
				for (TableColumn column : new ArrayList<>(block.getColumns())) {
					column.tDelete();
				}
			}
			if (element instanceof CellPlacement place) {
				place.setCellRow(null);
				place.setCellColumn(null);
			}
			forget(element);
		}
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
		return KBSetup.getSingleKBTest(ServiceTestSetup.createSetup(TestTableLayout.class,
			ModelService.Module.INSTANCE, LabelProviderService.Module.INSTANCE, PersonManager.Module.INSTANCE));
	}

}
