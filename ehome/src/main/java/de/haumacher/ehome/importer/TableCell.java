/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.ehome.importer;

import javax.xml.stream.Location;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import com.top_logic.basic.CalledByReflection;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.config.annotation.Name;
import com.top_logic.basic.config.annotation.TagName;
import com.top_logic.basic.logging.Level;
import com.top_logic.xio.importer.binding.ImportContext;
import com.top_logic.xio.importer.handlers.ConfiguredImportHandler;
import com.top_logic.xio.importer.handlers.ImportPart;

/**
 * Imports the cell an element of the structure takes in the table of the block containing it (ETS:
 * <code>Cell="row,column"</code>, haumacher/ehome #232) into the <code>cellRow</code> and
 * <code>cellColumn</code> of the object being imported (<code>ehome.operational:CellPlacement</code>).
 *
 * <p>
 * The numbers count from 1, as ETS writes them. A value that is not two such numbers separated by a
 * comma is reported with the element's ID and left out: the element stands outside the table.
 * </p>
 */
public class TableCell<C extends TableCell.Config<?>> extends ConfiguredImportHandler<C> {

	/** The attribute of the row of the cell. */
	static final String CELL_ROW = "cellRow";

	/** The attribute of the column of the cell. */
	static final String CELL_COLUMN = "cellColumn";

	/**
	 * Configuration of {@link TableCell}.
	 */
	@TagName("table-cell")
	public interface Config<I extends TableCell<?>> extends ConfiguredImportHandler.Config<I> {

		/**
		 * The XML attribute holding the cell.
		 */
		@Name("xml-attribute")
		@Mandatory
		String getXmlAttribute();

	}

	/**
	 * Creates a {@link TableCell} from configuration.
	 */
	@CalledByReflection
	public TableCell(InstantiationContext context, C config) {
		super(context, config);
	}

	@Override
	public Object importXml(ImportContext context, XMLStreamReader in) throws XMLStreamException {
		String cell = in.getAttributeValue(null, getConfig().getXmlAttribute());
		if (cell != null) {
			set(context, this, in.getLocation(), context.getVar(ImportContext.THIS_VAR), in.getAttributeValue(null, "Id"),
				cell);
		}
		return null;
	}

	/**
	 * Sets the cell written as the given text on the given object.
	 *
	 * @param id
	 *        The ID of the element naming the cell, for the report of a cell that cannot be read.
	 */
	static void set(ImportContext context, ImportPart handler, Location location, Object obj, String id, String cell) {
		int[] parsed = parse(cell);
		if (parsed == null) {
			context.log(Level.WARN, MasterDataUpdates.position(location),
				I18NConstants.WARN_CELL_INVALID__ELEMENT_CELL.fill(id == null ? "" : id, cell), null);
			return;
		}
		context.setProperty(handler, obj, CELL_ROW, Integer.valueOf(parsed[0]));
		context.setProperty(handler, obj, CELL_COLUMN, Integer.valueOf(parsed[1]));
	}

	/**
	 * The row and the column of the cell written as the given text (<code>row,column</code>, each a number
	 * from 1); <code>null</code> if the text is no cell.
	 */
	public static int[] parse(String cell) {
		if (cell == null) {
			return null;
		}
		String[] parts = cell.split(",", -1);
		if (parts.length != 2) {
			return null;
		}
		try {
			int row = Integer.parseInt(parts[0].trim());
			int column = Integer.parseInt(parts[1].trim());
			return row >= 1 && column >= 1 ? new int[] { row, column } : null;
		} catch (NumberFormatException ex) {
			return null;
		}
	}

}
