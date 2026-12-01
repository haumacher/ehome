/*
 * Copyright (c) 2018 Bernhard Haumacher
 */
package de.haumacher.ehome.importer;

import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;
import java.util.function.Function;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;

import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamReader;
import javax.xml.stream.util.StreamReaderDelegate;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

import com.top_logic.basic.AbortExecutionException;
import com.top_logic.basic.Log;
import com.top_logic.basic.Logger;
import com.top_logic.basic.SyserrProtocol;
import com.top_logic.basic.config.ConfigurationException;
import com.top_logic.basic.config.ConfigurationItem;
import com.top_logic.basic.config.ConfigurationReader;
import com.top_logic.basic.config.DefaultInstantiationContext;
import com.top_logic.basic.config.PolymorphicConfiguration;
import com.top_logic.basic.config.TypedConfiguration;
import com.top_logic.basic.exception.I18NFailure;
import com.top_logic.basic.i18n.log.BufferingI18NLog;
import com.top_logic.basic.io.Content;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.ClassRelativeBinaryContent;
import com.top_logic.basic.logging.Level;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResourcesModule;
import com.top_logic.basic.xml.XMLStreamUtil;
import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.knowledge.service.KnowledgeBaseException;
import com.top_logic.layout.provider.MetaLabelProvider;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLObject;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.util.error.TopLogicException;
import com.top_logic.xio.importer.binding.DefaultImportContext;
import com.top_logic.xio.importer.binding.ImportContext;
import com.top_logic.xio.importer.binding.ModelBinding;
import com.top_logic.xio.importer.handlers.DispatchingImporter;
import com.top_logic.xio.importer.handlers.Handler;

import de.haumacher.ehome.calculation.DeviceButtons;
import de.haumacher.ehome.calculation.DeviceCalculations;
import de.haumacher.ehome.calculation.DeviceValidations;
import de.haumacher.ehome.knx.ExtIds;
import de.haumacher.ehome.model.operational.Button;
import de.haumacher.ehome.model.operational.CalculationParameter;
import de.haumacher.ehome.model.operational.Channel;
import de.haumacher.ehome.model.operational.ParameterCalculation;
import de.haumacher.ehome.model.operational.ParameterValidation;
import de.haumacher.ehome.model.operational.Program;
import de.haumacher.ehome.model.physical.Connector;
import de.haumacher.ehome.model.physical.ParameterSetting;
import de.haumacher.ehome.modules.ModuleParts;
import de.haumacher.ehome.programming.DeviceConfiguration;
import de.haumacher.ehome.programming.PluginRequirements;

/**
 * Imports an ETS project file (<code>.knxproj</code>) or a product file of a manufacturer
 * (<code>.knxprod</code>) into the model, as described in
 * <code>etsImporter.xml</code>, and collects the messages of the import (see
 * {@link #getMessages()}).
 *
 * @author <a href="mailto:bhu@top-logic.com">Bernhard Haumacher</a>
 */
public class Importer {

	/**
	 * Prefix of the system ID of an entry of the project archive, see {@link #getMessages()}.
	 */
	public static final String ENTRY_SCHEME = "knxproj:";

	/**
	 * Prefix of the folder of a manufacturer's data in an archive, and of the manufacturer's ID.
	 */
	static final String MANUFACTURER_PREFIX = "M-";

	/**
	 * Prefix of the folder (and the signature) of a project in an archive.
	 */
	static final String PROJECT_PREFIX = "P-";

	/**
	 * Infix of the name of the entry of an application program in the folder of its manufacturer
	 * (<code>M-xxxx/M-xxxx_A-….xml</code>).
	 */
	private static final String PROGRAM_INFIX = "_A-";

	/**
	 * Qualified name of the type of application programs.
	 */
	private static final String PROGRAM_TYPE = "ehome.operational:Program";

	private static final String SETTING_TYPE = "ehome.physical:ParameterSetting";

	private static final String CONNECTOR_TYPE = "ehome.physical:Connector";

	private static final String DEVICE_TYPE = "ehome.physical:Device";

	private static final String CALCULATION_TYPE = "ehome.operational:ParameterCalculation";

	private static final String VALIDATION_TYPE = "ehome.operational:ParameterValidation";

	private static final String BUTTON_TYPE = "ehome.operational:Button";

	/**
	 * Name of the folder holding the baggage of a manufacturer (pictures, help and plug-in files of
	 * ETS), and of its index <code>Baggages.xml</code> beside it.
	 */
	static final String BAGGAGES = "Baggages";

	/**
	 * Name of the index of a manufacturer's baggage, see {@link #BAGGAGES}.
	 */
	static final String BAGGAGES_INDEX = BAGGAGES + ".xml";

	/**
	 * Suffix of the archive holding the project part of an ETS 5/6 project file
	 * (<code>P-xxxx.zip</code>).
	 */
	private static final String ARCHIVE_SUFFIX = ".zip";

	/**
	 * Beginning of the namespace of the KNX project schema; the schema version follows.
	 */
	private static final String SCHEMA_NAMESPACE = "http://knx.org/xml/project/";

	/**
	 * The entry of an archive holding the master data.
	 */
	private static final String MASTER_DATA_ENTRY = "knx_master.xml";

	private JoiningModelBinding _binding;

	private Set<String> _manufacturers = new LinkedHashSet<>();

	private BufferingI18NLog _messages = new BufferingI18NLog();

	/** The encoding of the names of the entries of the archive being imported, see {@link #names}. */
	private Charset _names = StandardCharsets.UTF_8;

	/**
	 * The size limit of a file of a manufacturer's baggage, see {@link #setBaggageSizeLimit(long)}.
	 */
	private long _baggageSizeLimit = BaggageImport.DEFAULT_SIZE_LIMIT;

	/**
	 * The number of application programs the last import read (created or skipped as known).
	 */
	private int _programFiles;

	/**
	 * The files of manufacturers the last import replaced by a newer version.
	 */
	private List<TLObject> _replacedBaggage = List.of();

	private static final String CHANNEL_TYPE = "ehome.operational:Channel";

	/**
	 * The languages of the application programs the last import read.
	 */
	private ProgramLanguages _programLanguages = new ProgramLanguages();

	/**
	 * The icons and help texts the program files read name (haumacher/ehome #156, #157).
	 */
	private ProgramResourcesImport _resources = new ProgramResourcesImport();

	/**
	 * The project password for the current import, <code>null</code> if none was given.
	 */
	private String _password;

	/**
	 * The highest project schema version of the files read so far by the current import.
	 */
	private int _schema;

	/**
	 * The progress of the current import.
	 */
	private EntryProgress _progress = new EntryProgress(ImportProgress.NONE, 0, 0, Set.of());

	/**
	 * The application programs the last import of a product file could not import, with the reason,
	 * see {@link #getFailedPrograms()}.
	 */
	private Map<String, ResKey> _failedPrograms = new LinkedHashMap<>();

	/**
	 * The log of the current import.
	 */
	private Log _log;

	/**
	 * The mapping of <code>etsImporter.xml</code> for the current import.
	 */
	private Handler _configured;

	/**
	 * The known master data of the current import, see {@link MasterDataUpdates}.
	 */
	private MasterDataUpdates _updates;

	/**
	 * Creates a {@link Importer}.
	 *
	 */
	public Importer(ModelBinding binding) {
		_binding = new JoiningModelBinding(binding);
	}

	/**
	 * Imports the XML entries of the given project file (<code>.knxproj</code>) in one pass.
	 *
	 * @param contents
	 *        The contents of the archive read beforehand, whose opened project archives are used;
	 *        <code>null</code> to open them here.
	 */
	private void importProject(ZipInputStream zip, ImportContext context, ArchiveContents contents)
			throws XMLStreamException, IOException {
		FilterInputStream entryIn = new FilterInputStream(zip) {
			@Override
			public void close() throws IOException {
				zip.closeEntry();
			}
		};
		Handler handler = _configured;
		// The files the manufacturers ship with their data (haumacher/ehome #154).
		BaggageImport baggage = new BaggageImport(_baggageSizeLimit);
		Map<String, Map<String, byte[]>> projectArchives = new LinkedHashMap<>();
		String last = null;
		ZipEntry entry;
		while ((entry = nextEntry(zip, last)) != null) {
			String name = entry.getName();
			last = name;
			String[] path = name.split("/");
			addManufacturer(path);
			if (entry.isDirectory()) {
				continue;
			}
			if (readBaggage(baggage, name, path, entryIn)) {
				continue;
			}
			if (isProgram(path)) {
				byte[] program = entryIn.readAllBytes();
				_programFiles++;
				scanModules(context, program);
				ProgramFacts facts = new ProgramFacts(program);
				markLoadProcedures(facts);
				importXml(context, handler, name, new ByteArrayInputStream(program));
				completeAssigns(facts);
				completeButtons(facts);
				completeLayouts(facts);
				completeRequirements(facts);
				completeChannelNumbers(facts);
				completeManufacturerCheck(facts);
				completeCouplerStyle(facts);
				baggage.readProgramReferences(program);
				_resources.read(program);
			} else if (name.endsWith(".xml")) {
				importEntry(context, handler, name, entryIn);
			} else if (isProjectArchive(name, path)) {
				// ETS 5/6: the project part is an archive of its own (protected by the project
				// password or not). It is opened at once (or was opened when the contents were
				// read), so that a missing or wrong password is refused before anything else is
				// read, and imported after the master and manufacturer data it refers to, which
				// may follow it in the file.
				Map<String, byte[]> opened = contents == null ? null : contents.getProjectArchives().get(name);
				projectArchives.put(name,
					opened != null ? opened : ProtectedProject.read(name, zip.readAllBytes(), _schema, _password));
			}
		}
		for (Entry<String, Map<String, byte[]>> archive : projectArchives.entrySet()) {
			String archiveName = archive.getKey();
			String folder = archiveName.substring(0, archiveName.length() - ARCHIVE_SUFFIX.length());
			for (Entry<String, byte[]> projectEntry : archive.getValue().entrySet()) {
				String name = projectEntry.getKey();
				if (name.endsWith(".xml")) {
					String qualified = name.contains("/") ? name : folder + "/" + name;
					importXml(context, handler, qualified, new ByteArrayInputStream(projectEntry.getValue()));
				}
			}
		}
		// After the master and manufacturer data, before the references are resolved (when the import
		// context is closed): the programs and products of the file refer to the files by their IDs.
		baggage.apply(context, _binding, _messages);
		baggage.completePrograms(_binding, _messages);
		_replacedBaggage = baggage.getReplaced();
	}

	/**
	 * Imports the product file (<code>.knxprod</code>) in the given source in two passes
	 * (haumacher/ehome #160): first everything the application programs share (master data,
	 * catalogs, hardware, files), then the application programs, each with an import context of its
	 * own and, if the import is committed step by step, in a transaction of its own.
	 *
	 * @param shared
	 *        The context of the import, which reads the shared data, and resolves the references
	 *        from the shared data to the programs when the programs are read.
	 */
	private void importProducts(ArchiveSource source, ImportContext shared, ImportSteps steps)
			throws XMLStreamException, IOException, KnowledgeBaseException {
		BaggageImport baggage = new BaggageImport(_baggageSizeLimit);
		try (InputStream in = source.open()) {
			ZipInputStream zip = new ZipInputStream(in, _names);
			FilterInputStream entryIn = entryStream(zip);
			Handler handler = _configured;
			String last = null;
			ZipEntry entry;
			while ((entry = nextEntry(zip, last)) != null) {
				String name = entry.getName();
				last = name;
				String[] path = name.split("/");
				addManufacturer(path);
				checkProductEntry(name, path);
				if (entry.isDirectory() || readBaggage(baggage, name, path, entryIn) || isProgram(path)) {
					continue;
				}
				if (name.endsWith(".xml")) {
					importEntry(shared, handler, name, entryIn);
				}
			}
		}
		if (_manufacturers.isEmpty()) {
			throw new TopLogicException(I18NConstants.ERROR_NO_MANUFACTURER_DATA);
		}
		// Before the programs, which refer to the files by their IDs.
		baggage.apply(shared, _binding, _messages);
		_replacedBaggage = baggage.getReplaced();
		// The master data are complete: decided before the programs refer to them.
		_updates.apply(shared);
		steps.commitShared();
		if (steps.isStepwise()) {
			_binding.release(null);
		}

		try (InputStream in = source.open()) {
			ZipInputStream zip = new ZipInputStream(in, _names);
			FilterInputStream entryIn = entryStream(zip);
			String last = null;
			ZipEntry entry;
			while ((entry = nextEntry(zip, last)) != null) {
				String name = entry.getName();
				last = name;
				if (!entry.isDirectory() && isProgram(name.split("/"))) {
					importProgram(shared, name, entryIn.readAllBytes(), baggage, steps);
				}
			}
		}
		if (_programFiles == 0) {
			_messages.log(Level.INFO, I18NConstants.INFO_NO_PROGRAM_IN_PRODUCT_DATA);
		}
		baggage.completePrograms(_binding, _messages);
	}

	/**
	 * Imports the program file with the given name and content of a product file, in an import
	 * context of its own; if the import is committed step by step, in a transaction of its own,
	 * rolled back alone and reported if it fails.
	 */
	private void importProgram(ImportContext shared, String name, byte[] content, BaggageImport baggage,
			ImportSteps steps) throws XMLStreamException, IOException, KnowledgeBaseException {
		_programFiles++;
		String file = name.substring(name.lastIndexOf('/') + 1);
		String id = file.substring(0, file.length() - ".xml".length());
		int mark = _binding.mark();
		try {
			try (ImportContext context = newContext()) {
				scanModules(context, content);
				ProgramFacts facts = new ProgramFacts(content);
				markLoadProcedures(facts);
				importXml(context, _configured, name, new ByteArrayInputStream(content));
				completeAssigns(facts);
				completeButtons(facts);
				completeLayouts(facts);
				completeRequirements(facts);
				completeChannelNumbers(facts);
				completeManufacturerCheck(facts);
				completeCouplerStyle(facts);
				baggage.readProgramReferences(content);
				_resources.read(content);
				HiddenProgramValues.reportPending(context);
			}
			// The references of the program are resolved: its icons and help texts.
			_resources.apply(_binding, _messages);
			List<Object> created = _binding.getCreatedSince(mark);
			// The references of the shared data to the program (the hardware running it).
			for (Map.Entry<String, Object> known : _binding.getIdsSince(mark, id).entrySet()) {
				shared.assignId(known.getValue(), known.getKey());
			}
			ExtIds.raiseImported(created);
			checkCalculations(created);
			checkValidations(created);
			checkButtons(created);
			steps.commitProgram(id);
		} catch (AbortExecutionException ex) {
			throw ex;
		} catch (RuntimeException | XMLStreamException | IOException ex) {
			if (!steps.isStepwise()) {
				throw ex;
			}
			steps.rollback(ex);
			Logger.error("Program '" + id + "' not imported: " + ex.getMessage(), ex, Importer.class);
			ResKey reason = ex instanceof I18NFailure failure ? failure.getErrorKey()
				: ex instanceof XMLStreamException ? new ProgramFileException(ex).getErrorKey()
				: I18NConstants.REASON_PROGRAM_IMPORT_ERROR__DETAIL.fill(ProgramFileException.detail(ex));
			_failedPrograms.put(id, reason);
			_messages.log(Level.ERROR, I18NConstants.ERROR_PROGRAM_NOT_IMPORTED__PROGRAM_REASON.fill(id, reason));
		} finally {
			if (steps.isStepwise()) {
				_binding.release(id);
				_programLanguages.release();
			}
		}
	}

	private static FilterInputStream entryStream(ZipInputStream zip) {
		return new FilterInputStream(zip) {
			@Override
			public void close() throws IOException {
				zip.closeEntry();
			}
		};
	}

	/**
	 * Records the manufacturer whose folder holds the entry with the given path.
	 */
	private void addManufacturer(String[] path) {
		if (path.length > 1 && path[0].startsWith(MANUFACTURER_PREFIX)) {
			_manufacturers.add(path[0]);
		}
	}

	/**
	 * Reads the entry with the given name if it is the baggage of a manufacturer (its index or one
	 * of its files), see {@link BaggageImport}.
	 *
	 * @return Whether the entry was read.
	 */
	private static boolean readBaggage(BaggageImport baggage, String name, String[] path, InputStream entryIn)
			throws IOException, XMLStreamException {
		if (BaggageImport.isIndex(path)) {
			baggage.readIndex(entryIn);
			return true;
		}
		if (BaggageImport.isFile(path)) {
			baggage.readFile(path[0] + name.substring(path[0].length() + BAGGAGES.length() + 1), entryIn);
			return true;
		}
		return false;
	}

	/**
	 * Scans the dynamic modules of the application programs of the given program file
	 * (haumacher/ehome #119, see {@link ModuleScan}) for the handlers reading them, and plans the
	 * completion of a program an earlier import left without its modules (see
	 * {@link ModuleCompletion}).
	 */
	private void scanModules(ImportContext context, byte[] content) throws IOException {
		if (!ModuleScan.mentionsModules(content)) {
			return;
		}
		ModuleScan modules = ModuleScan.get(context);
		Document document = null;
		for (String id : modules.scan(content)) {
			if (modules.getRefusal(id) != null) {
				continue;
			}
			Program existing = existingProgram(id);
			if (existing != null && Boolean.TRUE.equals(existing.getUsesModulesOrNull())) {
				if (document == null) {
					document = ModuleScan.parse(content);
				}
				try {
					modules.complete(id, ModuleCompletion.plan(ModuleScan.dynamicOf(document, id), existing));
				} catch (ModuleCompletion.Mismatch ex) {
					Logger.warn("Program '" + id + "' cannot be completed: " + ex.getMessage(), Importer.class);
					_messages.log(Level.WARN, I18NConstants.WARN_MODULES_NOT_COMPLETED__PROGRAM.fill(id));
				}
			}
		}
	}

	/**
	 * Marks the known programs of the given program file whose load procedures and messages an earlier import read
	 * with an older {@link Program#LOAD_PROCEDURES_REVISION revision} as read in the current one, if the file has
	 * nothing a newer revision reads than theirs ({@link ProgramFileScan#loadProceduresRevision()}): there is
	 * nothing to complete. The parts are the switches among the steps (<code>choose</code>, haumacher/ehome #230),
	 * the messages with the handlings of the failures of steps (<code>Messages</code>, <code>OnError</code>, #231),
	 * the mask and inversion of comparisons (<code>Mask</code>, <code>Invert</code>, #234) and the messages of the
	 * parameter types (<code>ValidationErrorRef</code>, #235). A program whose file
	 * may have a newer part stays unmarked and has its load procedures and messages read again by the import of
	 * the file ({@link CompleteModules}).
	 */
	private void markLoadProcedures(ProgramFacts facts) {
		int needed = facts.scan().loadProceduresRevision();
		if (needed >= Program.LOAD_PROCEDURES_REVISION) {
			return;
		}
		for (String id : facts.scan().getProgramIds()) {
			Program existing = existingProgram(id);
			if (existing == null) {
				continue;
			}
			int read = existing.loadProceduresRevision();
			if (read < Program.LOAD_PROCEDURES_REVISION && needed <= read) {
				existing.setLoadProceduresRead(Integer.valueOf(Program.LOAD_PROCEDURES_REVISION));
			}
		}
	}

	/**
	 * Adds the assignments (<code>Assign</code>, haumacher/ehome #142) of the given program file to the
	 * known programs an earlier import left without them (<code>assignsRead</code> not set), see
	 * {@link AssignCompletion}; the programs this import created read them themselves.
	 */
	private void completeAssigns(ProgramFacts facts) throws IOException {
		byte[] content = facts.content();
		if (!facts.scan().mentionsAssigns() || facts.complete(Program::getAssignsReadOrNull)) {
			return;
		}
		Document document = null;
		for (String id : facts.programIds()) {
			Program existing = existingProgram(id);
			if (existing == null || Boolean.TRUE.equals(existing.getAssignsReadOrNull())) {
				continue;
			}
			if (document == null) {
				document = ModuleScan.parse(content);
			}
			Element program = ModuleScan.program(document, id);
			if (program == null) {
				continue;
			}
			try {
				int count = AssignCompletion.complete(program, existing);
				existing.setAssignsRead(true);
				if (count > 0) {
					_messages.log(Level.INFO, I18NConstants.INFO_ASSIGNS_COMPLETED__PROGRAM_COUNT.fill(id, count));
				}
			} catch (ModuleCompletion.Mismatch ex) {
				Logger.warn("Program '" + id + "' cannot be completed: " + ex.getMessage(), Importer.class);
				_messages.log(Level.WARN, I18NConstants.WARN_ASSIGNS_NOT_COMPLETED__PROGRAM.fill(id));
			}
		}
	}

	/**
	 * Adds the buttons of the parameter dialog (<code>Button</code>, haumacher/ehome #158) of the given
	 * program file to the known programs an earlier import left without them (<code>buttonsRead</code>
	 * not set), see {@link ButtonCompletion}; the programs this import created read them themselves.
	 */
	private void completeButtons(ProgramFacts facts) throws IOException {
		byte[] content = facts.content();
		if (!facts.scan().mentionsButtons() || facts.complete(Program::getButtonsReadOrNull)) {
			return;
		}
		Document document = null;
		for (String id : facts.programIds()) {
			Program program = existingProgram(id);
			if (program == null || Boolean.TRUE.equals(program.getButtonsReadOrNull())) {
				continue;
			}
			if (document == null) {
				document = ModuleScan.parse(content);
			}
			Element xml = ModuleScan.program(document, id);
			if (xml == null) {
				continue;
			}
			try {
				List<Button> added = ButtonCompletion.complete(xml, program);
				program.setButtonsRead(true);
				if (!added.isEmpty()) {
					_messages.log(Level.INFO,
						I18NConstants.INFO_BUTTONS_COMPLETED__PROGRAM_COUNT.fill(id, added.size()));
					reportButtons(added);
				}
			} catch (ModuleCompletion.Mismatch ex) {
				Logger.warn("Program '" + id + "' cannot be completed: " + ex.getMessage(), Importer.class);
				_messages.log(Level.WARN, I18NConstants.WARN_BUTTONS_NOT_COMPLETED__PROGRAM.fill(id));
			}
		}
	}

	/**
	 * Adds the parts of the layout of the parameter dialog of the given program file to the known programs an
	 * earlier import read with an older {@link Program#LAYOUT_REVISION revision}: the table layouts of the
	 * parameter blocks (<code>Layout</code>, <code>Rows</code>, <code>Columns</code> and the <code>Cell</code> of a
	 * placement, haumacher/ehome #232), the separators and the blocks shown within their page
	 * (<code>ParameterSeparator</code>, <code>ParameterBlock@Inline</code>, #239), see {@link LayoutCompletion}. A
	 * program whose file has nothing a newer revision reads than its own ({@link ProgramFileScan#layoutRevision()})
	 * is marked as read in the current revision without reading the file; the programs this import created read
	 * everything themselves. The buttons are completed before, the layouts depend on the IDs of the blocks and the
	 * places of the references and count the buttons where the database has them.
	 */
	private void completeLayouts(ProgramFacts facts) throws IOException {
		int needed = facts.scan().layoutRevision();
		List<String> scanned = facts.scan().getProgramIds();
		if (scanned != null) {
			boolean incomplete = false;
			for (String id : scanned) {
				Program existing = existingProgram(id);
				if (existing == null) {
					continue;
				}
				int read = existing.layoutRevision();
				if (read < Program.LAYOUT_REVISION) {
					if (needed <= read) {
						existing.setLayoutRevision(Integer.valueOf(Program.LAYOUT_REVISION));
					} else {
						incomplete = true;
					}
				}
			}
			if (!incomplete) {
				return;
			}
		}
		byte[] content = facts.content();
		Document document = null;
		for (String id : facts.programIds()) {
			Program program = existingProgram(id);
			if (program == null) {
				continue;
			}
			int read = program.layoutRevision();
			if (read >= Program.LAYOUT_REVISION) {
				continue;
			}
			if (needed <= read) {
				program.setLayoutRevision(Integer.valueOf(Program.LAYOUT_REVISION));
				continue;
			}
			if (document == null) {
				document = ModuleScan.parse(content);
			}
			Element xml = ModuleScan.program(document, id);
			if (xml == null) {
				continue;
			}
			try {
				LayoutCompletion.Result result = LayoutCompletion.complete(xml, program, read);
				program.setLayoutRevision(Integer.valueOf(Program.LAYOUT_REVISION));
				if (result.tables() > 0) {
					_messages.log(Level.INFO, I18NConstants.INFO_LAYOUTS_COMPLETED__PROGRAM_COUNT.fill(id, result.tables()));
				}
				if (result.separators() > 0 || result.inline() > 0) {
					_messages.log(Level.INFO, I18NConstants.INFO_DIALOG_COMPLETED__PROGRAM_SEPARATORS_BLOCKS.fill(id,
						result.separators(), result.inline()));
				}
			} catch (ModuleCompletion.Mismatch ex) {
				Logger.warn("Program '" + id + "' cannot be completed: " + ex.getMessage(), Importer.class);
				_messages.log(Level.WARN, I18NConstants.WARN_LAYOUTS_NOT_COMPLETED__PROGRAM.fill(id));
			}
		}
	}

	/**
	 * Completes the known application programs of the given program file that an earlier import read
	 * without their requirements (haumacher/ehome #159, see {@link ExtensionRequirements}); the programs
	 * this import created read them themselves.
	 */
	private void completeRequirements(ProgramFacts facts) throws IOException {
		if (!facts.scan().mentionsExtensions()
			|| facts.complete(program -> _binding.isCreated(program) ? Boolean.TRUE : program.getRequirementsReadOrNull())) {
			return;
		}
		for (Map.Entry<String, Set<String>> entry : facts.requirements().entrySet()) {
			Program existing = existingProgram(entry.getKey());
			if (existing == null || _binding.isCreated(existing)) {
				continue;
			}
			ExtensionRequirements.complete(existing, entry.getValue(), _messages);
		}
	}

	/**
	 * Switches off the check of the device's manufacturer for the known programs of the given program
	 * file that say so (<code>Options@LegacyDoNotCheckManufacturerId</code>), which an import before
	 * haumacher/ehome #224 did not read: their check stands at its default (checked). Only a file
	 * switching it off is read (see {@link ProgramFileScan}).
	 */
	private void completeManufacturerCheck(ProgramFacts facts) throws IOException {
		if (!facts.scan().mayHaveNoManufacturerCheck()) {
			return;
		}
		for (String id : facts.noManufacturerCheck()) {
			Program existing = existingProgram(id);
			if (existing == null || _binding.isCreated(existing) || existing.getNoManufacturerCheck()) {
				continue;
			}
			existing.setNoManufacturerCheck(true);
			_messages.log(Level.INFO, I18NConstants.INFO_NO_MANUFACTURER_CHECK_COMPLETED__PROGRAM.fill(id));
		}
	}

	/**
	 * Gives the known programs of the given program file that say so the new programming style of the
	 * line couplers (<code>Options@LineCoupler0912NewProgrammingStyle</code>), which an import before
	 * haumacher/ehome #229 did not read: their style stands at its default (the old one). Only a file
	 * saying the new style is read (see {@link ProgramFileScan}).
	 */
	private void completeCouplerStyle(ProgramFacts facts) throws IOException {
		if (!facts.scan().mayHaveNewCouplerStyle()) {
			return;
		}
		for (String id : facts.newCouplerStyle()) {
			Program existing = existingProgram(id);
			if (existing == null || _binding.isCreated(existing)
				|| Boolean.TRUE.equals(existing.getLineCouplerNewProgrammingStyleOrNull())) {
				continue;
			}
			existing.setLineCouplerNewProgrammingStyle(true);
			_messages.log(Level.INFO, I18NConstants.INFO_COUPLER_STYLE_COMPLETED__PROGRAM.fill(id));
		}
	}

	/**
	 * Gives the channels of known programs the numbers an import before haumacher/ehome #162 could not
	 * read: a number that is not an integer ("18d") was reported and left out while the number was an
	 * integer in the model. Only such numbers are looked for, so a file without them costs the scan of its
	 * bytes (see {@link ProgramFileScan}).
	 */
	private void completeChannelNumbers(ProgramFacts facts) throws IOException {
		if (!facts.scan().mentionsChannels() || !facts.scan().mayHaveTextChannelNumbers()) {
			return;
		}
		Map<String, String> numbers = facts.textChannelNumbers();
		if (numbers.isEmpty()) {
			return;
		}
		TLClass type = (TLClass) TLModelUtil.findType(CHANNEL_TYPE);
		for (Channel channel : MetaElementUtil.getAllDirectInstancesOf(type, Channel.class)) {
			Object id = channel.getExtId();
			String number = id == null ? null : numbers.get(id.toString());
			if (number != null && channel.getNumber() == null && !_binding.isCreated(channel)) {
				channel.setNumber(number);
				_messages.log(Level.INFO, I18NConstants.INFO_CHANNEL_NUMBER_COMPLETED__CHANNEL_NUMBER.fill(id, number));
			}
		}
	}

	/**
	 * What the completions of known programs read from a program file (its program IDs, the
	 * requirements of its programs, the channel numbers that are not integers), read in one pass when
	 * the first of them is asked: a program file has megabytes, and each pass of its own cost as much
	 * as the others together (haumacher/ehome #208).
	 */
	private static final class ProgramFacts {

		private final byte[] _content;

		/**
		 * The requirements of each application program (the attributes of
		 * <code>ApplicationProgram/Static/Extension</code>, see
		 * {@link PluginRequirements#fromExtension(java.util.function.UnaryOperator)}), by the
		 * program's ID, in the order of the programs; <code>null</code> before the file is read.
		 */
		private Map<String, Set<String>> _requirements;

		/** The numbers of the channels that are not integers, by the channel's ID. */
		private Map<String, String> _textChannelNumbers;

		/** The IDs of the programs whose options switch off the check of the device's manufacturer. */
		private Set<String> _noManufacturerCheck;

		/** The IDs of the programs whose options say the new programming style of the line couplers. */
		private Set<String> _newCouplerStyle;

		/** The scan of the bytes of the file, <code>null</code> before it is asked for. */
		private ProgramFileScan _scan;

		ProgramFacts(byte[] content) {
			_content = content;
		}

		/**
		 * The scan of the bytes of the program file, which tells whether the file must be read for
		 * a completion.
		 */
		ProgramFileScan scan() {
			if (_scan == null) {
				_scan = ProgramFileScan.scan(_content);
			}
			return _scan;
		}

		/**
		 * Whether every application program of the file that exists has the given flag set: then a
		 * completion the flag records has nothing to do, without reading the file.
		 */
		boolean complete(Function<Program, Boolean> flag) {
			List<String> ids = scan().getProgramIds();
			if (ids == null) {
				return false;
			}
			for (String id : ids) {
				Program existing = existingProgram(id);
				if (existing != null && !Boolean.TRUE.equals(flag.apply(existing))) {
					return false;
				}
			}
			return true;
		}

		/**
		 * The content of the program file.
		 */
		byte[] content() {
			return _content;
		}

		/**
		 * The IDs of the application programs of the file, in their order.
		 */
		List<String> programIds() throws IOException {
			return new ArrayList<>(requirements().keySet());
		}

		/**
		 * The requirements of each application program of the file, by the program's ID.
		 */
		Map<String, Set<String>> requirements() throws IOException {
			read();
			return _requirements;
		}

		/**
		 * The IDs of the application programs of the file whose options switch off the check of the
		 * device's manufacturer (<code>LegacyDoNotCheckManufacturerId</code>).
		 */
		Set<String> noManufacturerCheck() throws IOException {
			read();
			return _noManufacturerCheck;
		}

		/**
		 * The IDs of the application programs of the file whose options say the new programming style
		 * of the line couplers (<code>LineCoupler0912NewProgrammingStyle</code>).
		 */
		Set<String> newCouplerStyle() throws IOException {
			read();
			return _newCouplerStyle;
		}

		/**
		 * The numbers of the channels of the file that are not integers, by the channel's ID.
		 */
		Map<String, String> textChannelNumbers() throws IOException {
			read();
			return _textChannelNumbers;
		}

		private void read() throws IOException {
			if (_requirements != null) {
				return;
			}
			Map<String, Set<String>> requirements = new LinkedHashMap<>();
			Map<String, String> numbers = new LinkedHashMap<>();
			Set<String> noManufacturerCheck = new LinkedHashSet<>();
			Set<String> newCouplerStyle = new LinkedHashSet<>();
			try {
				XMLStreamReader in = XMLStreamUtil.getDefaultInputFactory()
					.createXMLStreamReader(new ByteArrayInputStream(_content));
				try {
					Deque<String> elements = new ArrayDeque<>();
					String program = null;
					while (in.hasNext()) {
						int event = in.next();
						if (event == XMLStreamConstants.START_ELEMENT) {
							String name = in.getLocalName();
							if ("ApplicationProgram".equals(name)) {
								program = in.getAttributeValue(null, "Id");
								requirements.put(program, new LinkedHashSet<>());
							} else if ("Extension".equals(name) && program != null && "Static".equals(elements.peek())
								&& elements.size() >= 2 && "ApplicationProgram".equals(List.copyOf(elements).get(1))) {
								requirements.get(program).addAll(
									PluginRequirements.fromExtension(attribute -> in.getAttributeValue(null, attribute)));
							} else if ("Options".equals(name) && program != null) {
								if (ProgramFileScan.isSet(in.getAttributeValue(null, "LegacyDoNotCheckManufacturerId"))) {
									noManufacturerCheck.add(program);
								}
								if (ProgramFileScan.isSet(in.getAttributeValue(null, "LineCoupler0912NewProgrammingStyle"))) {
									newCouplerStyle.add(program);
								}
							} else if ("Channel".equals(name)) {
								String number = in.getAttributeValue(null, "Number");
								String id = in.getAttributeValue(null, "Id");
								if (id != null && number != null && !number.isBlank()
									&& !number.trim().matches("-?[0-9]+")) {
									numbers.put(id, number);
								}
							}
							elements.push(name);
						} else if (event == XMLStreamConstants.END_ELEMENT) {
							elements.pop();
						}
					}
				} finally {
					in.close();
				}
			} catch (XMLStreamException ex) {
				throw new ProgramFileException(ex);
			}
			_requirements = requirements;
			_textChannelNumbers = numbers;
			_noManufacturerCheck = noManufacturerCheck;
			_newCouplerStyle = newCouplerStyle;
		}
	}

	/**
	 * Whether the given content holds the given bytes.
	 *
	 * <p>
	 * A program file has megabytes, and every import of it looks for several markers that mostly do
	 * not occur (haumacher/ehome #208): the search skips ahead by the Boyer-Moore-Horspool rule, by up
	 * to the length of the marker per comparison, instead of comparing at every position.
	 * </p>
	 */
	static boolean mentions(byte[] content, byte[] marker) {
		int length = marker.length;
		if (length == 0) {
			return true;
		}
		int[] shift = new int[256];
		Arrays.fill(shift, length);
		for (int k = 0; k < length - 1; k++) {
			shift[marker[k] & 0xFF] = length - 1 - k;
		}
		byte lastByte = marker[length - 1];
		for (int n = 0, last = content.length - length; n <= last;) {
			byte current = content[n + length - 1];
			if (current == lastByte) {
				int k = length - 2;
				while (k >= 0 && content[n + k] == marker[k]) {
					k--;
				}
				if (k < 0) {
					return true;
				}
			}
			n += shift[current & 0xFF];
		}
		return false;
	}

	/**
	 * The application program with the given ID in the database, <code>null</code> if there is none.
	 */
	private static Program existingProgram(String id) {
		TLClass type = (TLClass) TLModelUtil.findType(PROGRAM_TYPE);
		for (Program program : MetaElementUtil.getAllDirectInstancesOf(type, Program.class)) {
			if (id.equals(program.getExtId())) {
				return program;
			}
		}
		return null;
	}

	/**
	 * Imports an XML entry of an archive (not a program file); the master data with the fingerprint of
	 * their content, by which the decisions about their known objects are remembered (see
	 * {@link MasterDataUpdates#setSource(byte[])}).
	 */
	private void importEntry(ImportContext context, Handler handler, String name, InputStream content)
			throws XMLStreamException, IOException {
		if (!MASTER_DATA_ENTRY.equals(name)) {
			importXml(context, handler, name, content);
			return;
		}
		byte[] masterData = content.readAllBytes();
		_updates.setSource(masterData);
		try {
			importXml(context, handler, name, new ByteArrayInputStream(masterData));
		} finally {
			_updates.setSource(null);
		}
	}

	private void importXml(ImportContext context, Handler handler, String name, InputStream content)
			throws XMLStreamException {
		Logger.info("Reading '" + name + "'.", Importer.class);
		_progress.beginEntry(name);

		// The entry name is the system ID, so that a message of the import names the file of the
		// archive. As an absolute URI: the parser resolves a relative one against the working
		// directory of the server.
		XMLStreamReader in = new SchemaVersionReader(XMLStreamUtil.getDefaultInputFactory()
			.createXMLStreamReader(ENTRY_SCHEME + name, content));
		handler.importXml(context, in);
		_progress.endEntry();
	}

	/**
	 * Reader recording the version of the project schema from the namespace of the root element,
	 * and telling the {@link EntryProgress} about the elements read.
	 */
	private final class SchemaVersionReader extends StreamReaderDelegate {

		private boolean _root = true;

		SchemaVersionReader(XMLStreamReader reader) {
			super(reader);
		}

		@Override
		public int next() throws XMLStreamException {
			int event = super.next();
			if (event == XMLStreamConstants.START_ELEMENT) {
				if (_root) {
					_root = false;
					_schema = Math.max(_schema, schemaVersion(getNamespaceURI()));
				}
				_progress.startElement(this);
			}
			return event;
		}

		@Override
		public int nextTag() throws XMLStreamException {
			int event;
			do {
				event = next();
			} while (event != XMLStreamConstants.START_ELEMENT && event != XMLStreamConstants.END_ELEMENT);
			return event;
		}
	}

	/**
	 * The version of the project schema a root element in the given namespace belongs to, 0 if it
	 * is not known.
	 */
	static int schemaVersion(String namespace) {
		if (namespace != null && namespace.startsWith(SCHEMA_NAMESPACE)) {
			try {
				return Integer.parseInt(namespace.substring(SCHEMA_NAMESPACE.length()));
			} catch (NumberFormatException ex) {
				// Not a version number, no information.
			}
		}
		return 0;
	}

	/**
	 * Whether the entry with the given path is an application program in the folder of its
	 * manufacturer (<code>M-xxxx/M-xxxx_A-….xml</code>).
	 */
	static boolean isProgram(String[] path) {
		return path.length == 2 && path[0].startsWith(MANUFACTURER_PREFIX)
			&& path[1].startsWith(path[0] + PROGRAM_INFIX) && path[1].endsWith(".xml");
	}

	/**
	 * Whether the entry with the given name and path is the project archive of ETS 5/6
	 * (<code>P-xxxx.zip</code>).
	 */
	static boolean isProjectArchive(String name, String[] path) {
		return path.length == 1 && name.startsWith(PROJECT_PREFIX) && name.endsWith(ARCHIVE_SUFFIX);
	}

	/**
	 * The next entry of the archive, refusing an archive that cannot be read, in particular one with
	 * an encrypted (password protected) entry.
	 */
	static ZipEntry nextEntry(ZipInputStream zip, String last) throws IOException {
		try {
			return zip.getNextEntry();
		} catch (ZipException ex) {
			// The JDK reads no encrypted entry and says so only in the message of the exception.
			String message = ex.getMessage();
			if (message != null && message.contains("encrypted")) {
				throw new TopLogicException(
					I18NConstants.ERROR_ENCRYPTED_ENTRY__AFTER.fill(last == null ? "-" : last), ex);
			}
			throw new TopLogicException(I18NConstants.ERROR_INVALID_ARCHIVE__DETAIL.fill(message), ex);
		}
	}

	/**
	 * Whether the entry with the given path is the baggage of a manufacturer
	 * (<code>M-xxxx/Baggages.xml</code> or below <code>M-xxxx/Baggages/</code>), which the import
	 * keeps as files of the manufacturer (see {@link BaggageImport}), and which is no XML entry of the
	 * mapping.
	 */
	static boolean isBaggage(String[] path) {
		return path.length > 1 && path[0].startsWith(MANUFACTURER_PREFIX)
			&& (BAGGAGES_INDEX.equals(path[1]) || (path.length > 2 && BAGGAGES.equals(path[1])));
	}

	/**
	 * Refuses an entry a product file must not hold: the part of a project.
	 */
	private static void checkProductEntry(String name, String[] path) {
		if (path[0].startsWith(PROJECT_PREFIX)) {
			throw new TopLogicException(I18NConstants.ERROR_PROJECT_IN_PRODUCT_DATA__ENTRY.fill(name));
		}
	}

	/**
	 * Sets the size limit of a file of a manufacturer's baggage: a larger file is not imported, the
	 * catalog lists it without its content, and the import reports it. By default
	 * {@link BaggageImport#DEFAULT_SIZE_LIMIT}.
	 *
	 * @param bytes
	 *        The largest number of bytes of a file whose content is imported.
	 */
	public void setBaggageSizeLimit(long bytes) {
		_baggageSizeLimit = bytes;
	}

	/**
	 * The messages the last {@link #importStream(InputStream)} reported: the warnings and errors of
	 * the import context, each with its location in the project file (the entry of the archive, line
	 * and column).
	 *
	 * <p>
	 * They are written to the application log as well. A message does not change the outcome of the
	 * import: a value that does not fit its type, for instance, is kept as text and reported.
	 * </p>
	 */
	public List<BufferingI18NLog.Entry> getMessages() {
		return _messages.getEntries();
	}

	/**
	 * Imports the ETS project file (<code>.knxproj</code>) read from the given stream.
	 *
	 * @see #getMessages()
	 */
	public void importStream(InputStream in)
			throws IOException, XMLStreamException, ConfigurationException {
		importStream(in, null);
	}

	/**
	 * Imports the ETS project file (<code>.knxproj</code>) read from the given stream, whose project
	 * may be protected by the given password.
	 *
	 * <p>
	 * A protected project without a password, or with a password that does not open it, is refused
	 * with a {@link TopLogicException} naming the reason.
	 * </p>
	 *
	 * @param password
	 *        The project password, <code>null</code> or empty if none was given.
	 *
	 * @see #getMessages()
	 */
	public void importStream(InputStream in, String password)
			throws IOException, XMLStreamException, ConfigurationException {
		_password = password;
		importStream(source(in), false, null, ImportProgress.NONE, ImportSteps.NONE);
	}

	/**
	 * Imports the ETS project file (<code>.knxproj</code>) read from the given stream, whose
	 * contents were read beforehand, reporting the progress to the given callback (haumacher/ehome
	 * #84).
	 *
	 * @param password
	 *        The project password, <code>null</code> or empty if none was given; the project
	 *        archive was opened with it already by {@link ArchiveContents#read}.
	 * @param contents
	 *        The contents of the file, read from it by {@link ArchiveContents#read}.
	 * @param progress
	 *        The callback reporting the progress, which may stop the import with an
	 *        {@link com.top_logic.basic.AbortExecutionException}.
	 *
	 * @see #importStream(InputStream, String)
	 */
	public void importStream(InputStream in, String password, ArchiveContents contents, ImportProgress progress)
			throws IOException, XMLStreamException, ConfigurationException {
		_password = password;
		importStream(source(in), false, contents, progress, ImportSteps.NONE);
	}

	/**
	 * Imports the product file (<code>.knxprod</code>) of a manufacturer read from the given stream:
	 * the master data, catalogs, hardware and application programs, with the same mapping as a
	 * project file, without a project, in the caller's transaction.
	 *
	 * <p>
	 * A product file holding a project, an encrypted entry, or no data of a manufacturer is refused
	 * with a {@link TopLogicException} naming the reason. The files the manufacturer ships with its
	 * data (baggage) are kept with the manufacturer (haumacher/ehome #154).
	 * </p>
	 *
	 * @see #getMessages()
	 * @see #getManufacturerIds()
	 * @see #getCreated(String)
	 * @see #getKnown(String)
	 */
	public void importProductData(InputStream in)
			throws IOException, XMLStreamException, ConfigurationException {
		_password = null;
		importStream(bytes(in), true, null, ImportProgress.NONE, ImportSteps.NONE);
	}

	/**
	 * Imports the product file (<code>.knxprod</code>) of a manufacturer read from the given stream,
	 * whose contents were read beforehand, reporting the progress to the given callback
	 * (haumacher/ehome #84), in the caller's transaction.
	 *
	 * @param contents
	 *        The contents of the file, read from it by {@link ArchiveContents#read}.
	 * @param progress
	 *        The callback reporting the progress, which may stop the import with an
	 *        {@link com.top_logic.basic.AbortExecutionException}.
	 *
	 * @see #importProductData(InputStream)
	 */
	public void importProductData(InputStream in, ArchiveContents contents, ImportProgress progress)
			throws IOException, XMLStreamException, ConfigurationException {
		_password = null;
		importStream(bytes(in), true, contents, progress, ImportSteps.NONE);
	}

	/**
	 * Imports the given product file (<code>.knxprod</code>) of a manufacturer, whose contents were
	 * read beforehand, reporting the progress to the given callback, in the given steps
	 * (haumacher/ehome #160).
	 *
	 * <p>
	 * The file is read twice: first everything the application programs share (master data,
	 * catalogs, hardware, files), then the application programs, one by one. Committed step by step,
	 * the shared data are committed first, then each program in a transaction of its own; a program
	 * that cannot be imported is rolled back alone and reported (see {@link #getFailedPrograms()}),
	 * and the import goes on with the next one.
	 * </p>
	 *
	 * @param data
	 *        The file.
	 * @param contents
	 *        The contents of the file, read from it by {@link ArchiveContents#read}.
	 * @param progress
	 *        The callback reporting the progress, which may stop the import with an
	 *        {@link com.top_logic.basic.AbortExecutionException}: the step it is at is not imported.
	 * @param steps
	 *        The transactions of the import.
	 *
	 * @see #importProductData(InputStream)
	 */
	public void importProductData(BinaryData data, ArchiveContents contents, ImportProgress progress,
			ImportSteps steps) throws IOException, XMLStreamException, ConfigurationException {
		_password = null;
		importStream(data::getStream, true, contents, progress, steps);
	}

	/**
	 * A source of an archive that can be read once (a project file is read in one pass).
	 */
	private static ArchiveSource source(InputStream in) {
		return new ArchiveSource() {
			@Override
			public InputStream open() {
				return in;
			}

			@Override
			public boolean isRepeatable() {
				return false;
			}
		};
	}

	/**
	 * A source of the archive in the given stream that can be read more than once.
	 */
	private static ArchiveSource bytes(InputStream in) throws IOException {
		byte[] content = in.readAllBytes();
		return () -> new ByteArrayInputStream(content);
	}

	/**
	 * Opens an archive to import.
	 */
	private interface ArchiveSource {

		/**
		 * Opens the archive.
		 */
		InputStream open() throws IOException;

		/**
		 * Whether the archive can be opened more than once.
		 */
		default boolean isRepeatable() {
			return true;
		}

	}

	/**
	 * The encoding of the names of the archive's entries not marked as UTF-8 (see
	 * {@link ArchiveContents#names(InputStream)}); UTF-8 for an archive that can be read only once
	 * and whose contents were not read beforehand.
	 */
	private static Charset names(ArchiveSource source, ArchiveContents contents) throws IOException {
		if (contents != null) {
			return contents.getNames();
		}
		if (!source.isRepeatable()) {
			return StandardCharsets.UTF_8;
		}
		try (InputStream in = source.open()) {
			return ArchiveContents.names(in);
		}
	}

	private void importStream(ArchiveSource source, boolean productData, ArchiveContents contents,
			ImportProgress progress, ImportSteps steps)
			throws IOException, XMLStreamException, ConfigurationException {
		_messages = new BufferingI18NLog();
		_names = names(source, contents);
		_progress = progress == ImportProgress.NONE
			? new EntryProgress(progress, 0, 0, Set.of())
			: new EntryProgress(progress, contents == null ? 0 : contents.getEntries(),
				contents == null ? 0 : contents.getPrograms(), knownPrograms());
		_log = new SyserrProtocol();
		DefaultInstantiationContext context = new DefaultInstantiationContext(_log);
		ConfigurationReader reader = new ConfigurationReader(context, Collections.singletonMap("handler",
			TypedConfiguration.getConfigurationDescriptor(DispatchingImporter.Config.class)));
		Content content = new ClassRelativeBinaryContent(Importer.class, "etsImporter.xml");
		reader.setSource(content);
		ConfigurationItem config = reader.read();
		_configured = (Handler) context.getInstance((PolymorphicConfiguration<?>) config);
		context.checkErrors();
		_binding.clearCreated();
		_manufacturers = new LinkedHashSet<>();
		_schema = 0;
		_programFiles = 0;
		_replacedBaggage = List.of();
		_failedPrograms = new LinkedHashMap<>();
		_updates = new MasterDataUpdates(_binding);
		_programLanguages = new ProgramLanguages();
		_resources = new ProgramResourcesImport();
		ModuleImport modules;
		try (ImportContext importContext = newContext()) {
			modules = ModuleImport.get(importContext);
			if (productData) {
				importProducts(source, importContext, steps);
			} else {
				try (InputStream in = source.open()) {
					importProject(new ZipInputStream(in, _names), importContext, contents);
				}
			}
			// Reported at the end of each program already; none is left unless a parameter lies
			// outside a program.
			HiddenProgramValues.reportPending(importContext);
			_updates.apply(importContext);
		} catch (KnowledgeBaseException ex) {
			throw new TopLogicException(I18NConstants.ERROR_COMMIT_FAILED__DETAIL.fill(ex.getMessage()), ex);
		}
		// The references are resolved: the icons and help texts of the programs of a project file (those of
		// a product file are applied per program).
		_resources.apply(_binding, _messages);
		List<Object> created = _binding.getCreated();
		// Numbers the app allocates for new objects lie above those of the imported ones.
		ExtIds.raiseImported(created);
		// The module instances of the devices, with their settings and objects (haumacher/ehome #119).
		modules.attach(getCreated(DEVICE_TYPE), _messages);
		dropUnresolvedProgramParts();
		if (!productData) {
			// The parameter calculations of the programs and devices read (haumacher/ehome #123); those
			// of a product file are checked per program.
			checkCalculations(created);
			// The parameter validations of the programs and devices read (haumacher/ehome #124), after
			// the calculations, which may have derived L values.
			checkValidations(created);
			// The buttons of the programs read (haumacher/ehome #158).
			checkButtons(created);
		}
		// All done only when the references are resolved, which the import context does when closed.
		_progress.finish();
	}

	/**
	 * A new context of the import, which reports to {@link #getMessages()}.
	 */
	private ImportContext newContext() {
		DefaultImportContext result = new DefaultImportContext(
			_log.asI18NLog(ResourcesModule.getInstance().getBundle(Locale.ENGLISH)).tee(_messages), _binding);
		result.set(JoiningModelBinding.PROPERTY, _binding);
		result.set(MasterDataUpdates.PROPERTY, _updates);
		result.set(ProgramLanguages.PROPERTY, _programLanguages);
		return result;
	}

	/**
	 * Removes the parameter settings and connectors of the devices the import created whose part of
	 * the application program it could not resolve, and reports them per device.
	 *
	 * <p>
	 * They refer to parts of module instances the import could not attach (see {@link ModuleImport}):
	 * of the dynamic modules of a program the import could not read (<code>ModuleDefs</code>, see
	 * {@link ReadModules}), or of an instance E-Home does not compute for the device's values, named
	 * by IDs of the form <code>MD-1_M-1_MI-1_P-2_R-3</code>. Kept
	 * without their part, they would fail the model's check of the mandatory reference and refuse the
	 * whole import (a production import of a project with MDT devices).
	 * </p>
	 */
	private void dropUnresolvedProgramParts() {
		Map<TLObject, int[]> dropped = new LinkedHashMap<>();
		for (TLObject setting : getCreated(SETTING_TYPE)) {
			if (setting.tValid() && ((ParameterSetting) setting).getParameter() == null) {
				dropped.computeIfAbsent(setting.tContainer(), d -> new int[2])[0]++;
				setting.tDelete();
			}
		}
		for (TLObject connector : getCreated(CONNECTOR_TYPE)) {
			if (connector.tValid() && ((Connector) connector).getPort() == null) {
				dropped.computeIfAbsent(connector.tContainer(), d -> new int[2])[1]++;
				connector.tDelete();
			}
		}
		for (Map.Entry<TLObject, int[]> entry : dropped.entrySet()) {
			_messages.log(Level.WARN, I18NConstants.WARN_UNRESOLVED_PROGRAM_PARTS__DEVICE_SETTINGS_OBJECTS.fill(
				MetaLabelProvider.INSTANCE.getLabel(entry.getKey()), Integer.valueOf(entry.getValue()[0]),
				Integer.valueOf(entry.getValue()[1])));
		}
	}

	/**
	 * Reports the parameter calculations the import read that E-Home cannot evaluate, and brings the
	 * values of the devices it created in line with the calculations of their programs (see
	 * {@link DeviceCalculations#imported(TLObject)}).
	 */
	private void checkCalculations(List<Object> created) {
		// Reported per import for the programs it read and those of the devices it read.
		Set<Program> programs = new LinkedHashSet<>();
		for (TLObject calculation : ofType(created, CALCULATION_TYPE)) {
			programs.add(ModuleParts.programOf(calculation));
		}
		List<TLObject> devices = ofType(created, DEVICE_TYPE);
		for (TLObject device : devices) {
			programs.add(DeviceConfiguration.program(device));
		}
		programs.remove(null);
		for (Program program : programs) {
			for (ParameterCalculation calculation : DeviceCalculations.all(program)) {
				ResKey problem = DeviceCalculations.problem(calculation);
				if (problem == null) {
					for (List<? extends CalculationParameter> side : List.of(calculation.getInputs(),
						calculation.getOutputs())) {
						for (CalculationParameter parameter : side) {
							if (parameter.getParameter() == null || DeviceCalculations.variable(parameter) == null) {
								problem = de.haumacher.ehome.calculation.I18NConstants.REASON_CALCULATION_PARAMETER_NOT_FOUND;
							}
						}
					}
				}
				if (problem != null) {
					_messages.log(Level.WARN,
						I18NConstants.WARN_CALCULATION_NOT_EVALUATED__PROGRAM_CALCULATION_PROBLEM.fill(
							program.getExtId(), DeviceCalculations.label(calculation), problem));
				}
			}
		}
		for (TLObject device : devices) {
			for (ResKey problem : DeviceCalculations.imported(device)) {
				_messages.log(Level.WARN, I18NConstants.WARN_CALCULATION_KEPT__DEVICE_PROBLEM.fill(
					MetaLabelProvider.INSTANCE.getLabel(device), problem));
			}
		}
	}

	/**
	 * Reports the parameter validations the import read that E-Home cannot evaluate, and the devices it
	 * created whose values a validation of their program refuses (see
	 * {@link DeviceValidations#imported(TLObject)}); the devices keep their values.
	 */
	private void checkValidations(List<Object> created) {
		Set<Program> programs = new LinkedHashSet<>();
		for (TLObject validation : ofType(created, VALIDATION_TYPE)) {
			programs.add(ModuleParts.programOf(validation));
		}
		List<TLObject> devices = ofType(created, DEVICE_TYPE);
		for (TLObject device : devices) {
			programs.add(DeviceConfiguration.program(device));
		}
		programs.remove(null);
		for (Program program : programs) {
			for (ParameterValidation validation : DeviceValidations.all(program)) {
				ResKey problem = DeviceValidations.problem(validation);
				if (problem == null) {
					for (CalculationParameter parameter : validation.getParameters()) {
						if (parameter.getParameter() == null || DeviceCalculations.variable(parameter) == null) {
							problem = de.haumacher.ehome.calculation.I18NConstants.REASON_VALIDATION_PARAMETER_NOT_FOUND;
						}
					}
				}
				if (problem != null) {
					_messages.log(Level.WARN,
						I18NConstants.WARN_VALIDATION_NOT_EVALUATED__PROGRAM_VALIDATION_PROBLEM.fill(
							program.getExtId(), DeviceValidations.label(validation), problem));
				}
			}
		}
		for (TLObject device : devices) {
			for (ResKey problem : DeviceValidations.imported(device)) {
				_messages.log(Level.WARN, I18NConstants.WARN_VALIDATION_FAILED__DEVICE_PROBLEM.fill(
					MetaLabelProvider.INSTANCE.getLabel(device), problem));
			}
		}
	}

	/**
	 * Reports the buttons of the parameter dialog the import read whose handler E-Home cannot run (see
	 * {@link DeviceButtons#problem(Button)}): they are disabled in the editor.
	 */
	private void checkButtons(List<Object> created) {
		List<Button> buttons = new ArrayList<>();
		for (TLObject element : ofType(created, BUTTON_TYPE)) {
			buttons.add((Button) element);
		}
		reportButtons(buttons);
	}

	/**
	 * Reports the given buttons whose handler E-Home cannot run.
	 */
	private void reportButtons(List<Button> buttons) {
		for (Button button : buttons) {
			ResKey problem = DeviceButtons.problem(button);
			if (problem != null) {
				Program program = ModuleParts.programOf(button);
				_messages.log(Level.WARN, I18NConstants.WARN_BUTTON_NOT_RUN__PROGRAM_BUTTON_PROBLEM.fill(
					program == null ? null : program.getExtId(), DeviceButtons.label(button), problem));
			}
		}
	}

	/**
	 * The IDs of the application programs that exist now.
	 */
	private static Set<String> knownPrograms() {
		Set<String> result = new HashSet<>();
		TLClass type = (TLClass) TLModelUtil.findType(PROGRAM_TYPE);
		for (Program program : MetaElementUtil.getAllInstancesOf(type, Program.class)) {
			Object id = program.getExtId();
			if (id != null) {
				result.add(id.toString());
			}
		}
		return result;
	}

	/**
	 * The number of application programs the file the last import read holds (each created or
	 * skipped as known); 0 for a product file without a program, such as one bringing only a driver.
	 */
	public int getProgramFiles() {
		return _programFiles;
	}

	/**
	 * The application programs of the product file the last import read that it could not import,
	 * by their IDs, with the reason; the import rolled each of them back alone and imported the
	 * others (haumacher/ehome #160). Empty for an import in one transaction, which fails instead.
	 */
	public Map<String, ResKey> getFailedPrograms() {
		return Collections.unmodifiableMap(_failedPrograms);
	}

	/**
	 * The files of manufacturers (baggage) known before the last import whose content it replaced by
	 * a newer version (haumacher/ehome #154).
	 */
	public List<TLObject> getReplacedBaggage() {
		return _replacedBaggage;
	}

	/**
	 * The version of the project schema of the file the last import read (11 for ETS 4, 23 for ETS
	 * 6.3), 0 if it is not known.
	 */
	public int getSchemaVersion() {
		return _schema;
	}

	/**
	 * The IDs of the manufacturers whose data (the folders <code>M-xxxx/</code>) the last import read.
	 */
	public Set<String> getManufacturerIds() {
		return _manufacturers;
	}

	/**
	 * The objects of the given type the last import created, in the order of their creation.
	 *
	 * @param typeName
	 *        The qualified name of the type, e.g. <code>ehome.operational:Program</code>.
	 */
	public List<TLObject> getCreated(String typeName) {
		return ofType(_binding.getCreated(), typeName);
	}

	/**
	 * The languages the last import added to the texts of known application programs (the
	 * languages a program imported earlier did not have), per program; programs without a new
	 * language are left out (haumacher/ehome #38).
	 */
	public Map<TLObject, Set<Locale>> getAddedLanguages() {
		return _programLanguages.getAdded();
	}

	/**
	 * The objects of the given type that existed before the last import, and which it found under
	 * their IDs: reused, skipped as known, or referenced.
	 *
	 * @param typeName
	 *        The qualified name of the type, e.g. <code>ehome.operational:Program</code>.
	 */
	public List<TLObject> getKnown(String typeName) {
		Set<Object> created = new HashSet<>(_binding.getCreated());
		return ofType(_binding.getResolved().stream().filter(obj -> !created.contains(obj)).toList(), typeName);
	}

	private List<TLObject> ofType(Collection<?> objects, String typeName) {
		List<TLObject> result = new ArrayList<>();
		for (Object obj : objects) {
			// Created objects the import removed again (dropUnresolvedProgramParts) are not listed.
			if (obj instanceof TLObject tlObject && tlObject.tValid() && _binding.isInstanceOf(tlObject, typeName)) {
				result.add(tlObject);
			}
		}
		return result;
	}

}
