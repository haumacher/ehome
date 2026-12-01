/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.ehome.importer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.w3c.dom.Element;

import com.top_logic.model.TLObject;

import de.haumacher.ehome.model.operational.AccessKind;
import de.haumacher.ehome.model.operational.BlockLayout;
import de.haumacher.ehome.model.operational.CellPlacement;
import de.haumacher.ehome.model.operational.ConfigFragment;
import de.haumacher.ehome.model.operational.EhomeOperationalFactory;
import de.haumacher.ehome.model.operational.ModuleDefinition;
import de.haumacher.ehome.model.operational.Option;
import de.haumacher.ehome.model.operational.ParameterGroup;
import de.haumacher.ehome.model.operational.ParameterView;
import de.haumacher.ehome.model.operational.Program;
import de.haumacher.ehome.model.operational.Rename;
import de.haumacher.ehome.model.operational.Repeat;
import de.haumacher.ehome.model.operational.Separator;
import de.haumacher.ehome.model.operational.SeparatorStyle;
import de.haumacher.ehome.model.operational.SharedPlacement;
import de.haumacher.ehome.model.operational.Switch;
import de.haumacher.ehome.model.operational.TableColumn;
import de.haumacher.ehome.model.operational.TableRow;

/**
 * Adds the parts of the layout of the parameter dialog an earlier import did not read to an application program,
 * from the program's file: those of the revisions newer than the one the program was read with
 * ({@link Program#layoutRevision()}, {@link Program#LAYOUT_REVISION}). Revision 1 is the table layouts of the
 * parameter blocks (ETS: <code>ParameterBlock@Layout</code>, <code>Rows</code>, <code>Columns</code> and the
 * <code>Cell</code> of a placement, haumacher/ehome #232), revision 2 the separators (<code>ParameterSeparator</code>
 * with its cell) and the blocks shown within their page (<code>ParameterBlock@Inline</code>, #239).
 *
 * <p>
 * Everything of a layout but the cells of the placements has an ID: a block of the file is the block of the
 * program with its ID, which gets the layout, the rows and the columns of the file (with their texts in the
 * default language of the program and in the languages the file translates them into) and its own cell. A block
 * the program does not hold (one of a module definition an earlier import did not read, which the import reads
 * with its layout when it reads the modules) is left out. The cell of a placement (<code>ParameterRefRef</code>)
 * belongs to its place: the places of a reference within a block (in the cases of its switches and its repeats,
 * not in a block within it) are, in the order of the file, the reference itself where the block holds its first
 * place, and its further places (<code>SharedPlacement</code>) in the order of the structure, as the import creates
 * them. The completion matches the places of each reference in the block by their position in this order;
 * <code>Repeat</code> counts only if the program's modules were read. If the two do not fit, nothing is added
 * ({@link ModuleCompletion.Mismatch}). A block that has rows or columns already keeps them, so the completion adds
 * each layout once.
 * </p>
 *
 * <p>
 * Revision 2: a block of the file shown inline is marked so in the program (by its ID). The separators are inserted
 * as {@link ButtonCompletion} inserts the buttons: the completion walks the structure of the file and of the program
 * in parallel (the dynamic part, and those of the module definitions if the program's modules were read) and
 * inserts a separator for each <code>ParameterSeparator</code> of the file at its position among the elements of its
 * container, with its text in the default language of the program and in the languages the file translates it
 * into, its style, its access and its cell, and the renames of the separators (<code>Rename</code> with the ID of a
 * separator of the file as its <code>RefId</code>), which the earlier import left out with them, likewise. A separator
 * or a rename whose ID the program has already is left as it is, so the completion adds each once. If the two structures do not fit, nothing of the program is completed.
 * </p>
 */
final class LayoutCompletion {

	private static final String PARAMETER_BLOCK = "ParameterBlock";

	private static final String PARAMETER_REF_REF = "ParameterRefRef";

	private static final String REPEAT = "Repeat";

	private static final String CELL = "Cell";

	private static final String TEXT = "Text";

	private static final String ID = "Id";

	/** The attribute of the text of a separator. */
	private static final String TEXT_ATTRIBUTE = "text";

	/** A cell to set: the place and the cell as the file writes it. */
	private record CellChange(CellPlacement place, int[] cell) {
		// Plain data.
	}

	/** A separator to add: its element and where it goes. */
	private record Insertion(Element xml, TLObject fragment, int index) {
		// Plain data.
	}

	/**
	 * What a completion added: the blocks laid out as tables, the separators, the blocks shown within their page.
	 */
	record Result(int tables, int separators, int inline) {
		// Plain data.
	}

	/** A layout to add: the block and its element. */
	private record LayoutChange(ParameterGroup block, Element xml) {
		// Plain data.
	}

	private static final String BUTTON = "Button";

	private static final String RENAME = "Rename";

	private final Program _program;

	private final boolean _modules;

	private final Map<String, ParameterGroup> _blocks = new HashMap<>();

	private final List<LayoutChange> _layouts = new ArrayList<>();

	private final List<CellChange> _cells = new ArrayList<>();

	/** The IDs of the separators the program has. */
	private final Set<String> _separators = new HashSet<>();

	/** The separators the program has, by their IDs. */
	private final Map<String, Separator> _separatorsById = new HashMap<>();

	/** The IDs of the renames the program has. */
	private final Set<String> _renames = new HashSet<>();

	/** The IDs of the separators of the file. */
	private final Set<String> _fileSeparators = new HashSet<>();

	private final Map<String, TLObject> _definitions = new HashMap<>();

	private final List<Insertion> _insertions = new ArrayList<>();

	private final List<ParameterGroup> _inline = new ArrayList<>();

	private LayoutCompletion(Program program) {
		_program = program;
		_modules = !Boolean.TRUE.equals(program.getUsesModulesOrNull());
		collectBlocks(program);
		for (ModuleDefinition definition : definitions(program.getModules(), new ArrayList<>())) {
			_definitions.put(definition.getExtId(), definition);
			collectBlocks(definition);
		}
	}

	private static List<ModuleDefinition> definitions(List<? extends ModuleDefinition> definitions,
			List<ModuleDefinition> result) {
		for (ModuleDefinition definition : definitions) {
			result.add(definition);
			definitions(definition.getModules(), result);
		}
		return result;
	}

	private void collectBlocks(TLObject fragment) {
		for (TLObject element : elements(fragment)) {
			if (element instanceof ParameterGroup block && block.getExtId() != null) {
				_blocks.putIfAbsent(block.getExtId(), block);
			}
			if (element instanceof Separator separator) {
				_separators.add(separator.getExtId());
				_separatorsById.put(separator.getExtId(), separator);
			}
			if (element instanceof Rename rename) {
				_renames.add(rename.getExtId());
			}
			collectBlocks(element);
		}
	}

	/**
	 * The structure elements directly in the given one: the content of a block, a channel, a case or a repeat, the
	 * cases of a switch.
	 */
	private static List<? extends TLObject> elements(TLObject fragment) {
		if (fragment instanceof ConfigFragment container) {
			return container.getContents();
		}
		if (fragment instanceof Switch choice) {
			return choice.getAlternatives();
		}
		return List.of();
	}

	/**
	 * Adds the parts of the layout of the parameter dialog of the given element of the file
	 * (<code>ApplicationProgram</code>) the given program lacks: those of the revisions newer than the given one.
	 *
	 * @param read
	 *        The revision the program was read with ({@link Program#layoutRevision()}).
	 * @return What the completion added.
	 * @throws ModuleCompletion.Mismatch
	 *         If the structure of the program does not fit the file; nothing is added then.
	 */
	static Result complete(Element xml, Program program, int read) throws ModuleCompletion.Mismatch {
		LayoutCompletion completion = new LayoutCompletion(program);
		if (read < 1) {
			for (Element block : descendants(xml, PARAMETER_BLOCK)) {
				completion.plan(block);
			}
		}
		if (read < 2) {
			completion.planDialog(xml);
		}
		return completion.apply(xml);
	}

	/**
	 * Plans revision 2: the blocks shown inline and the separators.
	 */
	private void planDialog(Element xml) throws ModuleCompletion.Mismatch {
		for (Element block : descendants(xml, PARAMETER_BLOCK)) {
			if (ProgramFileScan.isSet(value(block, "Inline"))) {
				ParameterGroup stored = _blocks.get(block.getAttribute(ID));
				if (stored != null && !stored.getInline()) {
					_inline.add(stored);
				}
			}
		}
		for (Element separator : descendants(xml, ButtonCompletion.PARAMETER_SEPARATOR)) {
			_fileSeparators.add(separator.getAttribute(ID));
		}
		Element dynamic = ModuleScan.child(xml, "Dynamic");
		if (dynamic != null) {
			walk(dynamic, null);
		}
		if (_modules) {
			walkDefinitions(ModuleScan.child(xml, "ModuleDefs"));
		}
	}

	private void walkDefinitions(Element definitions) throws ModuleCompletion.Mismatch {
		if (definitions == null) {
			return;
		}
		for (Element definition : ModuleScan.children(definitions, "ModuleDef")) {
			TLObject stored = _definitions.get(definition.getAttribute(ID));
			if (stored == null) {
				throw new ModuleCompletion.Mismatch("Missing module definition " + definition.getAttribute(ID) + ".");
			}
			Element dynamic = ModuleScan.child(definition, "Dynamic");
			if (dynamic != null) {
				walk(dynamic, stored);
			}
			walkDefinitions(ModuleScan.child(definition, "SubModuleDefs"));
		}
	}

	/**
	 * Walks the given element of the file and the given structure element of the program (<code>null</code> for the
	 * program itself, see {@link #_program}) in parallel, planning the separators the program lacks.
	 */
	private void walk(Element xml, TLObject fragment) throws ModuleCompletion.Mismatch {
		TLObject container = fragment == null ? _program : fragment;
		List<TLObject> contents = container instanceof ConfigFragment configured
			? new ArrayList<>(configured.getContents()) : new ArrayList<>();
		int index = 0;
		for (Element child : ModuleScan.childElements(xml)) {
			String name = child.getLocalName();
			if (ButtonCompletion.PARAMETER_SEPARATOR.equals(name)) {
				String id = child.getAttribute(ID);
				if (_separators.contains(id)) {
					// Read already: it stays at its place.
					if (index < contents.size() && contents.get(index) instanceof Separator present
						&& id.equals(present.getExtId())) {
						index++;
					}
				} else {
					_separators.add(id);
					_insertions.add(new Insertion(child, container, index));
				}
				continue;
			}
			if (RENAME.equals(name) && _fileSeparators.contains(child.getAttribute("RefId"))
				&& !_renames.contains(child.getAttribute(ID))) {
				// The rename of a separator, which an earlier import left out with the separator (haumacher/ehome #160).
				_renames.add(child.getAttribute(ID));
				_insertions.add(new Insertion(child, container, index));
				continue;
			}
			if (ButtonCompletion.countsWherePresent(name) || BUTTON.equals(name)) {
				// Counts where the database has it at this place.
				if (index < contents.size() && (BUTTON.equals(name) ? ButtonCompletion.is(contents.get(index), BUTTON)
					: ButtonCompletion.isPresent(contents.get(index), name))) {
					index++;
				}
				continue;
			}
			String type = ButtonCompletion.typeOf(name, _modules);
			if (type == null) {
				// Creates no structure element.
				continue;
			}
			index = ButtonCompletion.skipUncounted(contents, index);
			if (index >= contents.size()) {
				throw new ModuleCompletion.Mismatch("Missing structure element for " + name + ".");
			}
			TLObject option = contents.get(index++);
			switch (name) {
				case PARAMETER_REF_REF:
				case "ComObjectRefRef":
					ButtonCompletion.expectPlaced(option, child.getAttribute("RefId"));
					break;
				case "choose":
					ButtonCompletion.expect(option, type, null);
					List<Element> cases = ModuleScan.children(child, "when");
					List<? extends TLObject> alternatives = ((Switch) option).getAlternatives();
					if (cases.size() != alternatives.size()) {
						throw new ModuleCompletion.Mismatch("Cases of a switch differ.");
					}
					for (int n = 0; n < cases.size(); n++) {
						walk(cases.get(n), alternatives.get(n));
					}
					break;
				case "Module":
					ButtonCompletion.expect(option, type, child.getAttribute(ID));
					break;
				default:
					ButtonCompletion.expect(option, type, child.getAttribute(ID));
					walk(child, option);
					break;
			}
		}
		if (ButtonCompletion.skipUncounted(contents, index) != contents.size()) {
			throw new ModuleCompletion.Mismatch("Further structure elements in the database.");
		}
	}

	private void plan(Element xml) throws ModuleCompletion.Mismatch {
		boolean laidOut = !xml.getAttribute("Layout").isEmpty() || ModuleScan.child(xml, "Rows") != null
			|| ModuleScan.child(xml, "Columns") != null;
		String cell = xml.getAttribute(CELL);
		List<Element> placements = new ArrayList<>();
		collectPlacements(xml, placements);
		boolean cells = placements.stream().anyMatch(p -> !p.getAttribute(CELL).isEmpty());
		if (!laidOut && cell.isEmpty() && !cells) {
			return;
		}
		ParameterGroup block = _blocks.get(xml.getAttribute(ID));
		if (block == null) {
			// Not in the program: read with its layout where the import reads it.
			return;
		}
		if (laidOut && block.getRows().isEmpty() && block.getColumns().isEmpty()) {
			_layouts.add(new LayoutChange(block, xml));
		}
		if (!cell.isEmpty()) {
			cell(block, cell);
		}
		if (!cells) {
			return;
		}
		Map<String, List<CellPlacement>> places = new HashMap<>();
		collectPlaces(block, places);
		Map<String, Integer> seen = new HashMap<>();
		for (Element placement : placements) {
			String ref = placement.getAttribute("RefId");
			int index = seen.merge(ref, Integer.valueOf(1), Integer::sum).intValue() - 1;
			List<CellPlacement> stored = places.getOrDefault(ref, List.of());
			if (index >= stored.size()) {
				throw new ModuleCompletion.Mismatch("Missing place " + (index + 1) + " of " + ref + " in " + block.getExtId() + ".");
			}
			String placeCell = placement.getAttribute(CELL);
			if (!placeCell.isEmpty()) {
				cell(stored.get(index), placeCell);
			}
		}
		for (Map.Entry<String, List<CellPlacement>> entry : places.entrySet()) {
			int count = seen.getOrDefault(entry.getKey(), Integer.valueOf(0)).intValue();
			if (count != entry.getValue().size()) {
				throw new ModuleCompletion.Mismatch("Further places of " + entry.getKey() + " in " + block.getExtId() + ".");
			}
		}
	}

	private void cell(CellPlacement place, String cell) {
		int[] parsed = TableCell.parse(cell);
		if (parsed != null && place.getCellRow() == null && place.getCellColumn() == null) {
			_cells.add(new CellChange(place, parsed));
		}
	}

	/**
	 * The placements of parameter references within the given element of the file, in document order, without
	 * those of the blocks within it.
	 */
	private void collectPlacements(Element xml, List<Element> result) {
		for (Element child : ModuleScan.childElements(xml)) {
			String name = child.getLocalName();
			if (PARAMETER_REF_REF.equals(name)) {
				result.add(child);
			} else if (PARAMETER_BLOCK.equals(name) || REPEAT.equals(name) && !_modules) {
				continue;
			} else {
				collectPlacements(child, result);
			}
		}
	}

	/**
	 * The places of parameter references within the given structure element, by the IDs of the references, in the
	 * order of the structure, without those of the blocks within it.
	 */
	private void collectPlaces(TLObject fragment, Map<String, List<CellPlacement>> result) {
		for (TLObject element : elements(fragment)) {
			if (element instanceof ParameterView view) {
				add(result, view.getExtId(), view);
			} else if (element instanceof SharedPlacement shared) {
				if (shared.getPlaced() instanceof ParameterView placed) {
					add(result, placed.getExtId(), shared);
				}
			} else if (element instanceof ParameterGroup || element instanceof Repeat && !_modules) {
				continue;
			} else {
				collectPlaces(element, result);
			}
		}
	}

	private static void add(Map<String, List<CellPlacement>> result, String id, CellPlacement place) {
		result.computeIfAbsent(id, x -> new ArrayList<>()).add(place);
	}

	private Result apply(Element program) {
		if (!_layouts.isEmpty()) {
			Set<String> ids = new HashSet<>();
			for (LayoutChange change : _layouts) {
				for (Element entry : entries(change.xml())) {
					ids.add(entry.getAttribute(ID));
				}
			}
			Map<String, Map<Locale, String>> translations = ButtonCompletion.translations(program, ids);
			String defaultLanguage = program.getAttribute("DefaultLanguage");
			Locale locale = defaultLanguage.isEmpty() ? Locale.ENGLISH : I18NTexts.locale(defaultLanguage);
			EhomeOperationalFactory factory = EhomeOperationalFactory.getInstance();
			for (LayoutChange change : _layouts) {
				ParameterGroup block = change.block();
				Element xml = change.xml();
				if (block.getLayout() == null && !xml.getAttribute("Layout").isEmpty()) {
					block.setLayout(BlockLayout.type().getClassifier(xml.getAttribute("Layout")));
				}
				for (Element entry : entries(xml)) {
					String id = entry.getAttribute(ID);
					TLObject created;
					if ("Row".equals(entry.getLocalName())) {
						TableRow row = factory.createTableRow();
						row.setExtId(id);
						row.setName(value(entry, "Name"));
						row.setCollapseIfEmpty(isTrue(value(entry, "CollapseIfEmpty")));
						block.addRow(row);
						created = row;
					} else {
						TableColumn column = factory.createTableColumn();
						column.setExtId(id);
						column.setName(value(entry, "Name"));
						column.setWidth(value(entry, "Width"));
						column.setCollapseIfEmpty(isTrue(value(entry, "CollapseIfEmpty")));
						block.addColumn(column);
						created = column;
					}
					I18NTexts.set(created, "text", locale, value(entry, TEXT), true);
					for (Map.Entry<Locale, String> translation : translations.getOrDefault(id, Map.of()).entrySet()) {
						I18NTexts.set(created, "text", translation.getKey(), translation.getValue(), false);
					}
				}
			}
		}
		for (CellChange change : _cells) {
			change.place().setCellRow(Integer.valueOf(change.cell()[0]));
			change.place().setCellColumn(Integer.valueOf(change.cell()[1]));
		}
		for (ParameterGroup block : _inline) {
			block.setInline(true);
		}
		insertSeparators(program);
		return new Result(_layouts.size(),
			(int) _insertions.stream().filter(i -> !RENAME.equals(i.xml().getLocalName())).count(), _inline.size());
	}

	private void insertSeparators(Element program) {
		if (_insertions.isEmpty()) {
			return;
		}
		Set<String> ids = new HashSet<>();
		for (Insertion insertion : _insertions) {
			ids.add(insertion.xml().getAttribute(ID));
		}
		Map<String, Map<Locale, String>> translations = ButtonCompletion.translations(program, ids);
		String defaultLanguage = program.getAttribute("DefaultLanguage");
		Locale locale = defaultLanguage.isEmpty() ? Locale.ENGLISH : I18NTexts.locale(defaultLanguage);
		EhomeOperationalFactory factory = EhomeOperationalFactory.getInstance();
		Map<Insertion, Option> created = new HashMap<>();
		for (Insertion insertion : _insertions) {
			Element xml = insertion.xml();
			if (!RENAME.equals(xml.getLocalName())) {
				Separator separator = separator(factory, xml);
				_separatorsById.put(separator.getExtId(), separator);
				created.put(insertion, separator);
			}
		}
		for (Insertion insertion : _insertions) {
			Element xml = insertion.xml();
			if (RENAME.equals(xml.getLocalName())) {
				Rename rename = factory.createRename();
				rename.setExtId(xml.getAttribute(ID));
				rename.setTarget(_separatorsById.get(xml.getAttribute("RefId")));
				created.put(insertion, rename);
			}
		}
		Map<TLObject, Integer> inserted = new HashMap<>();
		for (Insertion insertion : _insertions) {
			Element xml = insertion.xml();
			String id = xml.getAttribute(ID);
			Option element = created.get(insertion);
			I18NTexts.set(element, TEXT_ATTRIBUTE, locale, value(xml, TEXT), true);
			for (Map.Entry<Locale, String> translation : translations.getOrDefault(id, Map.of()).entrySet()) {
				I18NTexts.set(element, TEXT_ATTRIBUTE, translation.getKey(), translation.getValue(), false);
			}
			ConfigFragment container = (ConfigFragment) insertion.fragment();
			int offset = inserted.getOrDefault(container, Integer.valueOf(0)).intValue();
			List<Option> contents = new ArrayList<>(container.getContents());
			contents.add(Math.min(insertion.index() + offset, contents.size()), element);
			container.setContents(contents);
			inserted.put(container, Integer.valueOf(offset + 1));
		}
	}

	/**
	 * A new separator as the given element of the file describes it (its texts are set by the caller).
	 */
	private static Separator separator(EhomeOperationalFactory factory, Element xml) {
		Separator separator = factory.createSeparator();
		separator.setExtId(xml.getAttribute(ID));
		separator.setName(value(xml, "Name"));
		String style = value(xml, "UIHint");
		if (style != null) {
			separator.setStyle(SeparatorStyle.type().getClassifier(style));
		}
		String access = value(xml, "Access");
		if (access != null) {
			separator.setAccess(AccessKind.type().getClassifier(access));
		}
		int[] cell = TableCell.parse(value(xml, CELL));
		if (cell != null) {
			separator.setCellRow(Integer.valueOf(cell[0]));
			separator.setCellColumn(Integer.valueOf(cell[1]));
		}
		return separator;
	}

	/**
	 * The rows and the columns of the given block of the file, in their order.
	 */
	private static List<Element> entries(Element block) {
		List<Element> result = new ArrayList<>();
		Element rows = ModuleScan.child(block, "Rows");
		if (rows != null) {
			result.addAll(ModuleScan.children(rows, "Row"));
		}
		Element columns = ModuleScan.child(block, "Columns");
		if (columns != null) {
			result.addAll(ModuleScan.children(columns, "Column"));
		}
		return result;
	}

	private static List<Element> descendants(Element root, String name) {
		List<Element> result = new ArrayList<>();
		org.w3c.dom.NodeList all = root.getElementsByTagNameNS("*", name);
		for (int n = 0; n < all.getLength(); n++) {
			result.add((Element) all.item(n));
		}
		return result;
	}

	private static String value(Element xml, String attribute) {
		String result = xml.getAttribute(attribute);
		return result.isEmpty() ? null : result;
	}

	/**
	 * Whether the given value of a boolean attribute of the file is set (<code>true</code> or <code>1</code>).
	 */
	private static boolean isTrue(String value) {
		return value != null && ("true".equals(value.trim()) || "1".equals(value.trim()));
	}

}
