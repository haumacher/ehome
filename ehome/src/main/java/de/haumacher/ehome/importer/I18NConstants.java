/*
 * Copyright (c) 2018 Bernhard Haumacher
 */
package de.haumacher.ehome.importer;

import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResKey1;
import com.top_logic.basic.util.ResKey2;
import com.top_logic.basic.util.ResKey3;
import com.top_logic.basic.util.ResKey4;
import com.top_logic.basic.util.ResKey5;
import com.top_logic.layout.I18NConstantsBase;

/**
 * Internationalization constants for this package.
 */
public class I18NConstants extends I18NConstantsBase {

	/**
	 * @en Error in file "{0}" line {1} column {2}: {3}
	 */
	public static ResKey ERROR_PROBLEM__FILE_LINE_COL_MSG;

	/**
	 * @en Error: No linking.
	 */
	public static ResKey ERROR_NO_LINKING;

	/**
	 * @en Error: Invalid part reference: {0}
	 */
	public static ResKey1 ERROR_INVALID_PART_REF__VALUE;

	/**
	 * @en Error: Cannot resolve part reference "{0}": {1}
	 */
	public static ResKey2 ERROR_UNRESOLVED_REFERENCE__ID_REF;

	/**
	 * @en Error: Cannot resolve ID: {0}
	 */
	public static ResKey1 ERROR_UNRESOLVED_ID__ID;

	/**
	 * @en Error: Duplicate ID: {0}
	 */
	public static ResKey1 ERROR_DUPLICATE_IDENTIFIER__ID;

	/**
	 * @en Error: No target for linking.
	 */
	public static ResKey ERROR_LINKING_NULL_TARGET;

	/**
	 * @en Error: No value for linking.
	 */
	public static ResKey ERROR_LINKING_NULL_VALUE;

	/**
	 * @en Parameter "{0}": {1}
	 */
	public static ResKey2 WARN_PARAMETER__NAME_PROBLEM;

	/**
	 * @en The file cannot be read: it holds an encrypted (password protected) entry, which follows the entry "{0}". Only unencrypted files can be imported.
	 */
	public static ResKey1 ERROR_ENCRYPTED_ENTRY__AFTER;

	/**
	 * @en The file is no readable ZIP archive: {0}
	 */
	public static ResKey1 ERROR_INVALID_ARCHIVE__DETAIL;

	/**
	 * @en The product file holds a project (entry "{0}"). Import a project file (.knxproj) in the projects view.
	 */
	public static ResKey1 ERROR_PROJECT_IN_PRODUCT_DATA__ENTRY;

	/**
	 * @en A newer version of the file "{0}" of the manufacturer, of {1}, replaces the content of the version of {2}.
	 */
	public static ResKey3 INFO_BAGGAGE_REPLACED__FILE_TIME_OLD;

	/**
	 * @en The file "{0}" of the manufacturer, kept earlier without its content, gains it now.
	 */
	public static ResKey1 INFO_BAGGAGE_COMPLETED__FILE;

	/**
	 * @en The file "{0}" of the manufacturer is larger than {1}, the limit for one file, and its content is not imported: the catalog lists the file without it.
	 */
	public static ResKey2 WARN_BAGGAGE_TOO_LARGE__FILE_LIMIT;

	/**
	 * @en The file "{0}" of the manufacturer is listed in the product data, but the imported file does not hold it: the catalog lists the file without its content.
	 */
	public static ResKey1 WARN_BAGGAGE_MISSING__FILE;

	/**
	 * @en The entry "{0}" lies among the files of the manufacturer, but the product data do not list it: it is not imported.
	 */
	public static ResKey1 WARN_BAGGAGE_NOT_LISTED__ENTRY;

	/**
	 * @en The files of the manufacturer "{0}" are not imported: the database has no such manufacturer and the file does not define it.
	 */
	public static ResKey1 WARN_BAGGAGE_NO_MANUFACTURER__MANUFACTURER;

	/**
	 * @en The file "{0}" of the manufacturer has no valid time ("{1}"); a later version of it cannot be recognized as newer.
	 */
	public static ResKey2 WARN_BAGGAGE_INVALID_TIME__FILE_TIME;

	/**
	 * @en The application program "{0}", imported earlier without the files of its manufacturer it names, is completed: it names {1} files now.
	 */
	public static ResKey2 INFO_PROGRAM_BAGGAGE_COMPLETED__PROGRAM_COUNT;

	/**
	 * @en The application program "{0}" names the file "{1}" of its manufacturer, which neither the database nor the file holds.
	 */
	public static ResKey2 WARN_PROGRAM_BAGGAGE_UNKNOWN__PROGRAM_FILE;

	/**
	 * @en The product file holds no application program: only its products and the files of the manufacturer are imported.
	 */
	public static ResKey INFO_NO_PROGRAM_IN_PRODUCT_DATA;

	/**
	 * @en The file holds no product data of a manufacturer (no folder "M-xxxx").
	 */
	public static ResKey ERROR_NO_MANUFACTURER_DATA;

	/**
	 * @en The application program "{0}" uses dynamic modules (ETS 5.6 and later) with "{1}", which E-Home cannot interpret: its modules are not imported, and a download of the program is refused.
	 */
	public static ResKey2 WARN_MODULES_NOT_READ__PROGRAM_CONSTRUCT;

	/**
	 * @en The application program "{0}", imported earlier without its dynamic modules, is completed: its module definitions and their placements are added. Import the projects of its devices again to give them their module instances, settings and group addresses.
	 */
	public static ResKey1 INFO_MODULES_COMPLETED__PROGRAM;

	/**
	 * @en The application program "{0}", imported earlier without its parameter calculations, is completed: its calculations are added. The devices of the program imported before keep their values; a change of a parameter computes the others from now on.
	 */
	public static ResKey1 INFO_CALCULATIONS_COMPLETED__PROGRAM;

	/**
	 * @en The application program "{0}" was imported earlier without its dynamic modules, and its structure in the database does not fit the file: the modules are not added, and a download of the program stays refused.
	 */
	public static ResKey1 WARN_MODULES_NOT_COMPLETED__PROGRAM;

	/**
	 * @en Device "{0}": {1} parameter settings and {2} communication objects refer to parts of its application program that were not found (e.g. of dynamic modules the import could not read, or a part a module does not have); they are left out.
	 */
	public static ResKey3 WARN_UNRESOLVED_PROGRAM_PARTS__DEVICE_SETTINGS_OBJECTS;

	/**
	 * @en Program {0}: E-Home cannot evaluate the parameter calculation {1}: {2} Its parameters cannot be changed in E-Home; the devices keep the values of the project file.
	 */
	public static ResKey3 WARN_CALCULATION_NOT_EVALUATED__PROGRAM_CALCULATION_PROBLEM;

	/**
	 * @en Device "{0}": the values of a parameter calculation could not be checked, the device keeps the values of the project file: {1}
	 */
	public static ResKey2 WARN_CALCULATION_KEPT__DEVICE_PROBLEM;

	/**
	 * @en The application program "{0}", imported earlier without its parameter validations, is completed: its validations are added. They check the values entered from now on.
	 */
	public static ResKey1 INFO_VALIDATIONS_COMPLETED__PROGRAM;

	/**
	 * @en The application program "{0}", imported earlier without parts of its load procedures (switches among the steps, handlings of their failures, masks and inversions of comparisons), is completed: its load procedures and messages are read again. A download performs the steps as the program defines them from now on.
	 */
	public static ResKey1 INFO_LOAD_PROCEDURES_COMPLETED__PROGRAM;

	/**
	 * @en The application program "{0}", imported earlier without the assignments of its structure, is completed: {1} assignments are added. The values they give take effect at once.
	 */
	public static ResKey2 INFO_ASSIGNS_COMPLETED__PROGRAM_COUNT;

	/**
	 * @en The application program "{0}" was imported earlier without the assignments of its structure, and its structure in the database does not fit the file: the assignments are not added.
	 */
	public static ResKey1 WARN_ASSIGNS_NOT_COMPLETED__PROGRAM;

	/**
	 * @en The application program "{0}", imported earlier without the buttons of its parameter dialog, is completed: {1} buttons are added.
	 */
	public static ResKey2 INFO_BUTTONS_COMPLETED__PROGRAM_COUNT;

	/**
	 * @en The application program "{0}" was imported earlier without the buttons of its parameter dialog, and its structure in the database does not fit the file: the buttons are not added.
	 */
	public static ResKey1 WARN_BUTTONS_NOT_COMPLETED__PROGRAM;

	/**
	 * @en Program {0}: E-Home cannot evaluate the parameter validation {1}: {2} Its parameters cannot be changed in E-Home; the devices keep the values of the project file.
	 */
	public static ResKey3 WARN_VALIDATION_NOT_EVALUATED__PROGRAM_VALIDATION_PROBLEM;

	/**
	 * @en Program {0}: E-Home cannot run the button {1} of the parameter dialog: {2} It is shown disabled with the reason.
	 */
	public static ResKey3 WARN_BUTTON_NOT_RUN__PROGRAM_BUTTON_PROBLEM;

	/**
	 * @en Device "{0}": the values of the project file do not pass a check of the manufacturer, the device keeps them: {1}
	 */
	public static ResKey2 WARN_VALIDATION_FAILED__DEVICE_PROBLEM;

	/**
	 * @en Device "{0}", module instance {1}: the project file gives the argument {2} the value "{3}", E-Home computes "{4}". The device''s memory was written with the other layout: a download of the device is refused until a full download you confirm writes E-Home''s layout.
	 */
	public static ResKey5 WARN_ARGUMENT_DIFFERS__DEVICE_INSTANCE_ARGUMENT_FILE_EHOME;

	/**
	 * @en Device "{0}": {1}
	 */
	public static ResKey2 WARN_MODULE_LAYOUT__DEVICE_PROBLEM;

	/**
	 * @en The named value "{0}" of a datapoint type is not a number: {1}
	 */
	public static ResKey2 WARN_NAMED_VALUE_NOT_A_NUMBER__ID_VALUE;

	/**
	 * @en The project "{0}" is protected by a password. Enter the project password to import it.
	 */
	public static ResKey1 ERROR_PASSWORD_REQUIRED__ENTRY;

	/**
	 * @en The password does not open the protected project "{0}". Check the project password.
	 */
	public static ResKey1 ERROR_WRONG_PASSWORD__ENTRY;

	/**
	 * @en The project "{0}" cannot be read: {1}
	 */
	public static ResKey2 ERROR_INVALID_PROJECT_ARCHIVE__ENTRY_DETAIL;

	/**
	 * @en {0} is defined differently in the master data of version {1} than in those of version {2}, from which E-Home took its definition. The definition of version {2} is kept.
	 */
	public static ResKey3 WARN_MASTER_DATA_DIFFER__OBJECT_VERSION_KNOWN;

	/**
	 * @en {0} is updated from its definition in the master data of version {1} to the one in the master data of version {2}.
	 */
	public static ResKey3 INFO_MASTER_DATA_UPDATED__OBJECT_KNOWN_VERSION;

	/**
	 * An object of the master data in the messages of {@link #INFO_MASTER_DATA_UPDATED__OBJECT_KNOWN_VERSION}
	 * and {@link #WARN_MASTER_DATA_DIFFER__OBJECT_VERSION_KNOWN}: the label of its type, its name and its ID.
	 *
	 * @en {0} "{1}" ({2})
	 */
	public static ResKey3 MASTER_DATA_OBJECT__TYPE_NAME_ID;

	/**
	 * An object of the master data without a name, see {@link #MASTER_DATA_OBJECT__TYPE_NAME_ID}.
	 *
	 * @en {0} {1}
	 */
	public static ResKey2 MASTER_DATA_OBJECT__TYPE_ID;

	/**
	 * @en Master data
	 */
	public static ResKey PROGRESS_MASTER_DATA;

	/**
	 * @en Manufacturer {0}: application program {1} ({2} of {3})
	 */
	public static ResKey4 PROGRESS_PROGRAM__MANUFACTURER_PROGRAM_NUMBER_COUNT;

	/**
	 * @en Manufacturer {0}: application program {1} already known
	 */
	public static ResKey2 PROGRESS_PROGRAM_KNOWN__MANUFACTURER_PROGRAM;

	/**
	 * @en Hardware and catalog of {0}
	 */
	public static ResKey1 PROGRESS_HARDWARE__MANUFACTURER;

	/**
	 * @en Project {0}
	 */
	public static ResKey1 PROGRESS_PROJECT__NAME;

	/**
	 * @en The file holds the project {0} with the ID {1}, not the project {2} with the ID {3}: a project is updated from an export of the same project in ETS only.
	 */
	public static ResKey4 ERROR_UPDATE_OTHER_PROJECT__FILE_ID_PROJECT_ID;

	/**
	 * @en The update of {0} from ETS is refused; the project stays as it was. Change it in E-Home or in ETS and update again:{1}
	 */
	public static ResKey2 ERROR_UPDATE_REFUSED__PROJECT_PROBLEMS;

	/**
	 * @en {0} was created in E-Home at the place of {1} of the file, which is another product.
	 */
	public static ResKey2 UPDATE_OTHER_PRODUCT__OBJECT_FILE;

	/**
	 * @en {0} was created in E-Home and is kept, but the file no longer has {1}, which holds it.
	 */
	public static ResKey2 UPDATE_CONTAINER_REMOVED__OBJECT_CONTAINER;

	/**
	 * @en The file no longer has {0}, which is used here: {1}
	 */
	public static ResKey2 UPDATE_REMOVED_IN_USE__OBJECT_REFERER;

	/**
	 * @en The file no longer has {0}, whose address an expression of the rule {1} names.
	 */
	public static ResKey2 UPDATE_REMOVED_IN_EXPRESSION__OBJECT_RULE;

	/**
	 * @en {0}: added {1}, changed {2}, removed {3}.
	 */
	public static ResKey4 UPDATE_CHANGES__KIND_ADDED_CHANGED_REMOVED;

	/**
	 * @en Created in E-Home and adopted by the file, with the ID of ETS: {0}
	 */
	public static ResKey1 UPDATE_ADOPTED__OBJECTS;

	/**
	 * @en Created in E-Home and not in the file, kept: {0}
	 */
	public static ResKey1 UPDATE_KEPT__OBJECTS;

	/**
	 * @en The file brings no changes; the project is unchanged.
	 */
	public static ResKey UPDATE_NO_CHANGES;

	/**
	 * @en {0} "{1}"
	 */
	public static ResKey2 UPDATE_OBJECT__KIND_NAME;

	/**
	 * @en The application program {0} was not imported: {1}
	 */
	public static ResKey2 ERROR_PROGRAM_NOT_IMPORTED__PROGRAM_REASON;

	/**
	 * @en The program file cannot be read: {0}
	 */
	public static ResKey1 REASON_PROGRAM_FILE_UNREADABLE__DETAIL;

	/**
	 * @en The import of the program failed: {0}
	 */
	public static ResKey1 REASON_PROGRAM_IMPORT_ERROR__DETAIL;

	/**
	 * @en The project "{0}" cannot be read: it is no ZIP archive.
	 */
	public static ResKey1 ERROR_NO_ZIP_ARCHIVE__ENTRY;

	/**
	 * @en The import could not be saved: {0}
	 */
	public static ResKey1 ERROR_COMMIT_FAILED__DETAIL;

	/**
	 * @en The rename {0} is left out: it names {1}, an element the program does not hold.
	 */
	public static ResKey2 WARN_RENAME_TARGET_NOT_IMPORTED__RENAME_TARGET;

	/**
	 * @en The application program "{0}" uses a plug-in of the manufacturer in ETS ({1}). E-Home edits and downloads what its product data declare, without the functions of the plug-in.
	 */
	public static ResKey2 INFO_PROGRAM_USES_PLUGIN__PROGRAM_REQUIREMENTS;

	/**
	 * @en The application program "{0}" needs in ETS what E-Home does not run ({1}): its devices can be planned, parameterized and connected, but E-Home cannot download them.
	 */
	public static ResKey2 WARN_PROGRAM_NOT_DOWNLOADABLE__PROGRAM_REQUIREMENTS;

	/**
	 * @en The channel {0}, imported earlier without its number, gets its number "{1}".
	 */
	public static ResKey2 INFO_CHANNEL_NUMBER_COMPLETED__CHANNEL_NUMBER;

	/**
	 * @en The program {0}, imported earlier without its options, does not check the manufacturer of the device on a download, as its product data say.
	 */
	public static ResKey1 INFO_NO_MANUFACTURER_CHECK_COMPLETED__PROGRAM;

	/**
	 * @en The program {0}, imported earlier without its options, is of the new programming style of the line couplers, as its product data say.
	 */
	public static ResKey1 INFO_COUPLER_STYLE_COMPLETED__PROGRAM;

	/**
	 * @en The application program "{0}" names {1} icons its icon archive does not hold, the first "{2}"; their elements show their text alone.
	 */
	public static ResKey3 WARN_PROGRAM_ICONS_MISSING__PROGRAM_COUNT_FIRST;

	/**
	 * @en The application program "{0}" names {1} help topics without a text in its default language; nothing is shown for them.
	 */
	public static ResKey2 WARN_PROGRAM_HELP_MISSING__PROGRAM_COUNT;

	/**
	 * @en The application program "{0}", imported earlier without its icons and help texts, gets them.
	 */
	public static ResKey1 INFO_PROGRAM_RESOURCES_COMPLETED__PROGRAM;

	/**
	 * @en The file "{0}" of the manufacturer cannot be unpacked ({1}); the icons or help texts it should hold are not shown.
	 */
	public static ResKey2 WARN_ARCHIVE_UNREADABLE__FILE_REASON;

	/**
	 * @en The file "{1}" in the archive "{0}" of the manufacturer is larger than {2} and is not unpacked.
	 */
	public static ResKey3 WARN_ARCHIVE_FILE_TOO_LARGE__FILE_ENTRY_LIMIT;

	/**
	 * @en The archive "{0}" of the manufacturer holds more than {1} files; only the first {1} are unpacked.
	 */
	public static ResKey2 WARN_ARCHIVE_TOO_MANY_FILES__FILE_LIMIT;

	/**
	 * @en The element "{0}" names the cell "{1}", which is not a row and a column number: it stands outside the table of its block.
	 */
	public static ResKey2 WARN_CELL_INVALID__ELEMENT_CELL;

	/**
	 * @en The application program "{0}", imported earlier without the table layouts of its parameter blocks, is completed: {1} blocks are laid out as tables.
	 */
	public static ResKey2 INFO_LAYOUTS_COMPLETED__PROGRAM_COUNT;

	/**
	 * @en The application program "{0}", imported earlier without the separators of its parameter dialog and its blocks shown within their pages, is completed: {1} separators are added, {2} blocks are shown within their pages.
	 */
	public static ResKey3 INFO_DIALOG_COMPLETED__PROGRAM_SEPARATORS_BLOCKS;

	/**
	 * @en The application program "{0}" was imported earlier without parts of the layout of its parameter dialog (tables, separators, blocks shown within their pages), and its structure in the database does not fit the file: the missing parts are not added.
	 */
	public static ResKey1 WARN_LAYOUTS_NOT_COMPLETED__PROGRAM;

	static {
		initConstants(I18NConstants.class);
	}
}
