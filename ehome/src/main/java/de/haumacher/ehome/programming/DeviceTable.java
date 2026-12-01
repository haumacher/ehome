/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.ehome.programming;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.top_logic.model.TLObject;

import de.haumacher.ehome.model.operational.TableColumn;
import de.haumacher.ehome.model.operational.TableRow;

/**
 * The table a page of a device's configuration is laid out as (haumacher/ehome #232), as the editor of the device
 * shows it (<code>projects/device-table.view.xml</code>), in one walk of the structure.
 *
 * <p>
 * The table is a dictionary: <code>headers</code> whether the rows and columns have headers (a table, not a grid),
 * <code>rowHeaders</code> and <code>columnHeaders</code> whether any row or column shows one, <code>columns</code>
 * the columns shown, each a dictionary of the <code>column</code> and its <code>header</code>, and
 * <code>rows</code> the rows shown, each a dictionary of the <code>row</code>, its <code>header</code> and its
 * <code>cells</code>, one per column shown: a dictionary of the <code>column</code> and the <code>items</code> in
 * the cell (parameters, communication objects and buttons of the page in the order of the page, see
 * {@link DeviceConfiguration#getTable(Object)}). A header is the text of the row or column in the device
 * ({@link DeviceTexts#header(TLObject, Object, Object)}), nothing for none.
 * </p>
 */
public final class DeviceTable {

	private DeviceTable() {
		// Static only.
	}

	/**
	 * The table the given page of the given device's configuration is laid out as, <code>null</code> for a page
	 * without one.
	 */
	public static Map<String, Object> of(TLObject device, Object page) {
		DeviceConfiguration.PageTable table = new DeviceConfiguration(device).getTable(page);
		if (table == null) {
			return null;
		}
		boolean headers = table.headers();
		boolean columnHeaders = false;
		List<Map<String, Object>> columns = new ArrayList<>();
		for (TableColumn column : table.columns()) {
			String header = headers ? DeviceTexts.header(device, page, column) : null;
			columnHeaders |= header != null;
			Map<String, Object> entry = new LinkedHashMap<>();
			entry.put("column", column);
			entry.put("header", header);
			columns.add(entry);
		}
		boolean rowHeaders = false;
		List<Map<String, Object>> rows = new ArrayList<>();
		for (TableRow row : table.rows()) {
			String header = headers ? DeviceTexts.header(device, page, row) : null;
			rowHeaders |= header != null;
			List<Map<String, Object>> cells = new ArrayList<>();
			for (TableColumn column : table.columns()) {
				Map<String, Object> cell = new LinkedHashMap<>();
				cell.put("column", column);
				cell.put("items", table.cell(row, column));
				cells.add(cell);
			}
			Map<String, Object> entry = new LinkedHashMap<>();
			entry.put("row", row);
			entry.put("header", header);
			entry.put("cells", cells);
			rows.add(entry);
		}
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("headers", Boolean.valueOf(headers));
		result.put("rowHeaders", Boolean.valueOf(rowHeaders));
		result.put("columnHeaders", Boolean.valueOf(columnHeaders));
		result.put("columns", columns);
		result.put("rows", rows);
		return result;
	}

}
