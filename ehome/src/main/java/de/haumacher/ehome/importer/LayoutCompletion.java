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

import de.haumacher.ehome.model.operational.BlockLayout;
import de.haumacher.ehome.model.operational.CellPlacement;
import de.haumacher.ehome.model.operational.ConfigFragment;
import de.haumacher.ehome.model.operational.EhomeOperationalFactory;
import de.haumacher.ehome.model.operational.ModuleDefinition;
import de.haumacher.ehome.model.operational.ParameterGroup;
import de.haumacher.ehome.model.operational.ParameterView;
import de.haumacher.ehome.model.operational.Program;
import de.haumacher.ehome.model.operational.Repeat;
import de.haumacher.ehome.model.operational.SharedPlacement;
import de.haumacher.ehome.model.operational.Switch;
import de.haumacher.ehome.model.operational.TableColumn;
import de.haumacher.ehome.model.operational.TableRow;

/**
 * Adds the table layouts of the parameter blocks (ETS: <code>ParameterBlock@Layout</code>, <code>Rows</code>,
 * <code>Columns</code> and the <code>Cell</code> of a placement, haumacher/ehome #232) to an application program
 * an earlier import read without them (<code>layoutsRead</code> not set), from the program's file.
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
 */
final class LayoutCompletion {

	private static final String PARAMETER_BLOCK = "ParameterBlock";

	private static final String PARAMETER_REF_REF = "ParameterRefRef";

	private static final String REPEAT = "Repeat";

	private static final String CELL = "Cell";

	private static final String TEXT = "Text";

	private static final String ID = "Id";

	/** A cell to set: the place and the cell as the file writes it. */
	private record CellChange(CellPlacement place, int[] cell) {
		// Plain data.
	}

	/** A layout to add: the block and its element. */
	private record LayoutChange(ParameterGroup block, Element xml) {
		// Plain data.
	}

	private final boolean _modules;

	private final Map<String, ParameterGroup> _blocks = new HashMap<>();

	private final List<LayoutChange> _layouts = new ArrayList<>();

	private final List<CellChange> _cells = new ArrayList<>();

	private LayoutCompletion(Program program) {
		_modules = !Boolean.TRUE.equals(program.getUsesModulesOrNull());
		collectBlocks(program);
		for (ModuleDefinition definition : definitions(program.getModules(), new ArrayList<>())) {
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
	 * Adds the table layouts of the given element of the file (<code>ApplicationProgram</code>) the given program
	 * lacks.
	 *
	 * @return The number of blocks laid out as tables by the completion.
	 * @throws ModuleCompletion.Mismatch
	 *         If the structure of the program does not fit the file; nothing is added then.
	 */
	static int complete(Element xml, Program program) throws ModuleCompletion.Mismatch {
		LayoutCompletion completion = new LayoutCompletion(program);
		for (Element block : descendants(xml, PARAMETER_BLOCK)) {
			completion.plan(block);
		}
		return completion.apply(xml);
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

	private int apply(Element program) {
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
		return _layouts.size();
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
