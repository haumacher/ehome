/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.ehome.runtime;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResKey.LiteralKey;
import com.top_logic.layout.provider.MetaLabelProvider;
import com.top_logic.model.TLObject;

import de.haumacher.ehome.knx.ExtIds;
import de.haumacher.ehome.knx.GA;
import de.haumacher.ehome.model.building.BuildingDefinition;
import de.haumacher.ehome.model.logical.GroupAddress;
import de.haumacher.ehome.model.logical.GroupRange;
import de.haumacher.ehome.model.project.Project;
import de.haumacher.ehome.model.runtime.BlockInstance;
import de.haumacher.ehome.model.runtime.ExternalBinding;
import de.haumacher.ehome.model.runtime.Function;
import de.haumacher.ehome.monitor.DatapointCodec.Dpt;
import de.haumacher.ehome.programming.GroupAddressTypes;
import de.haumacher.ehome.runtime.binary.CompileException;
import de.haumacher.ehome.runtime.binary.ImageCompiler;
import de.haumacher.ehome.rules.RuleLoader;
import de.haumacher.ehome.rules.RuleText.SyntaxError;
import de.haumacher.ehome.rules.Schedule;

/**
 * The runtime image of a project: the JSON document a HomeControl controller runs
 * (homecontrol <code>spec/runtime-image.md</code>, schema 1.6), derived from the project.
 *
 * <p>
 * The mapping:
 * </p>
 * <ul>
 * <li><code>image</code>: the project's external ID as <code>projectId</code>, its name, the
 * revision of the deployment, the time of the export and E-Home as generator.</li>
 * <li><code>settings</code>: the project's time zone, location and NTP server, each where set.</li>
 * <li><code>datapoints</code>: one per group address of the project that has a datapoint type (its
 * own, the one of a connected communication object, or a main type its objects' size decides: the
 * rule of {@link GroupAddressTypes#effective(TLObject)}), in
 * the order of the addresses, except the addresses of the time master (whose datapoints the
 * controller adds itself). The id is the address in three levels (<code>1/2/3</code>, stable
 * when the address is renamed), the label its name (a text of the project in the one language it is
 * written in, so a plain string, which the specification reads as the same label in every language),
 * the value type and unit follow from the
 * datapoint type. The flags are the address's runtime settings ({@link DatapointSettings}): writable
 * and read on start derived from the connected objects unless the user set them, readable, persist
 * and unit as set; the history derived from the charts of the control pages unless it is set by hand
 * ({@link HistoryConfig}, haumacher/ehome #73: the raw ring and the archives). A writable datapoint <code>transmit</code>s; a writable or readable one
 * sends and answers on its address (<code>send</code>), any other <code>listen</code>s on it. After
 * them the project's application datapoints (haumacher/ehome #59, {@link ApplicationDatapoints}),
 * owned by no technology: their own id, label, value type and flags, an empty <code>virtual</code>
 * member in place of a binding; one bound to a function of a Zigbee device (haumacher/ehome #40) with
 * its <code>zigbee</code> binding instead.</li>
 * <li><code>locations</code>: the parts of the project's buildings, each with its parent, in the order
 * of the building structure, depth-first (a building, then each of its floors followed by its rooms,
 * haumacher/ehome #71); buildings, floors and rooms by their kind, every other part (corridor,
 * stairway, distribution board, ...) as an area.</li>
 * <li><code>functions</code>: the project's functions (<code>ehome.runtime:Function</code>) but the
 * unused ones ({@link FunctionProposal#unused(TLObject)}, haumacher/ehome #98: functions whose main
 * role has no datapoint, proposed for a channel whose main object has no group address or made so by
 * the user, which the image leaves out without refusing and {@link #getUnusedFunctions()} counts), each with its identifier (derived from its name where it has none), its label (its name as a map of the
 * languages it has to its texts, haumacher/ehome #51: <code>{"de": "Taste 1", "en": "Button 1"}</code>;
 * a name of a program written only in German has only the German text), its room and the datapoints of the
 * roles of its kind; a role bound to an address of the time master names the controller's datapoint
 * of it (<code>knx.time</code>, ...), one bound to an application datapoint its id (haumacher/ehome
 * #61). The unit of a function without one is the one of its main
 * datapoint.</li>
 * <li><code>knx.timeMaster</code>: the project's time, date and date-time addresses with the
 * interval and the flags (unset flags are written as the specification's default, true).</li>
 * <li><code>history</code>: the project's history budget, where set.</li>
 * <li><code>schedules</code> and <code>rules</code>: the project's schedule entries and rules
 * (haumacher/ehome #57, {@link RuleExport}), each member only where the project has some.</li>
 * <li><code>external</code>: the project's external sources (haumacher/ehome #252,
 * {@link ExternalSources}), only where it has some; the application datapoints they feed are declared
 * without <code>virtual</code> and without an initial value.</li>
 * <li><code>ui.pages</code>: the project's control pages (haumacher/ehome #72, schema 1.1,
 * {@link PageExport}); without pages no <code>ui</code>, and the controller shows its generated room
 * overview.</li>
 * </ul>
 *
 * <p>
 * A group address without a datapoint type is left out and named in the {@link #getNotes() notes};
 * so is each datapoint a rule reads that nobody can be asked for after a restart ({@link RuleReads}).
 * Which object of the project a path of the image stands for is answered by
 * {@link #elementAt(String)}, so a refusal of the image is shown against the project.
 * </p>
 */
public final class RuntimeImage {

	/**
	 * The version of the schema of the images E-Home writes; 1.5 brings the parameter ids of the rule
	 * id characters (homecontrol <code>spec/rules.md</code> 2.1, haumacher/ehome #110); 1.6 the roles
	 * <code>atTop</code>, <code>atBottom</code> and <code>heatingLevel</code>, a heating of a number, a
	 * dimmer with its switching command alone, and rules writing an application datapoint that is not
	 * writable (haumacher/ehome #134, #136, #138); 1.7 the timelines of rules with states, the labels
	 * of states and the datapoints of the rules' states (haumacher/ehome #140).
	 */
	public static final String SCHEMA_VERSION = "1.7";

	/**
	 * The version of the schema of an image with a control page of minimum role
	 * <code>anonymous</code> (homecontrol <code>spec/runtime-image.md</code> 3.9, I12, haumacher/ehome
	 * #184): the page member <code>minimumRole</code>. An image without such a page is written in
	 * {@link #SCHEMA_VERSION}, so it stays the image it was (binary format 1.0).
	 */
	public static final String SCHEMA_VERSION_ANONYMOUS_PAGES = "1.8";

	/**
	 * The version of the schema of an image with an initial value of an application datapoint
	 * (homecontrol <code>spec/runtime-image.md</code> 3.3, haumacher/ehome #217): the datapoint member
	 * <code>initial</code>, binary format 1.2. Every application datapoint without a Zigbee function
	 * has one.
	 */
	public static final String SCHEMA_VERSION_INITIAL_VALUES = "1.9";

	/**
	 * The version of the schema of an image with a meter reading or a chart range of 6 h or 10 y
	 * (homecontrol <code>spec/runtime-image.md</code> 3.3, 3.9, homecontrol #115, haumacher/ehome #221):
	 * the history member <code>meter</code>, binary format 1.3, and the ranges <code>6h</code> and
	 * <code>10y</code>.
	 */
	public static final String SCHEMA_VERSION_METER = "1.10";

	/**
	 * The version of the schema of an image with an initial value of a persisted datapoint without
	 * <code>virtual</code> (homecontrol <code>spec/runtime-image.md</code> 3.3, homecontrol #124,
	 * haumacher/ehome #248): a group address the controller owns, binary format 1.4.
	 */
	public static final String SCHEMA_VERSION_PERSISTED_INITIAL = "1.11";

	/**
	 * The <code>presses</code> E-Home writes for a button whose press is the action of a Zigbee remote
	 * (homecontrol <code>spec/runtime-image.md</code> 3.5, 1.4; haumacher/ehome #70): the toggle a press,
	 * on and off, dim up and down, the dim stop a release.
	 */
	public static final Map<String, List<Long>> ACTION_PRESSES = actionPresses();

	private static Map<String, List<Long>> actionPresses() {
		Map<String, List<Long>> result = new LinkedHashMap<>();
		result.put("press", List.of(Long.valueOf(2)));
		result.put("on", List.of(Long.valueOf(1)));
		result.put("off", List.of(Long.valueOf(0)));
		result.put("up", List.of(Long.valueOf(3)));
		result.put("down", List.of(Long.valueOf(4)));
		result.put("release", List.of(Long.valueOf(5)));
		return Collections.unmodifiableMap(result);
	}

	/** The content type of the source form of an image (the JSON document). */
	public static final String CONTENT_TYPE = "application/json";

	/** The content type of the binary image the controller runs (homecontrol <code>spec/runtime-image.md</code> 9). */
	public static final String BINARY_CONTENT_TYPE = "application/octet-stream";

	private static final Pattern INDEXED = Pattern.compile("^(datapoints|locations|functions)\\[(\\d+)\\]");

	private final Map<String, Object> _json = new LinkedHashMap<>();

	private final List<TLObject> _datapointSources = new ArrayList<>();

	private final List<TLObject> _locationSources = new ArrayList<>();

	private final List<TLObject> _functionSources = new ArrayList<>();

	/** The ids of the locations by the building part they stand for. */
	private final Map<TLObject, String> _locationIds = new HashMap<>();

	/** The ids of the functions by the function they stand for. */
	private final Map<TLObject, String> _functionIds = new HashMap<>();

	/** The number of the project's unused functions, which the image leaves out. */
	private int _unusedFunctions;

	/** The objects of the project by the paths of <code>ui.pages</code>. */
	private final Map<String, TLObject> _uiSources = new HashMap<>();

	/** The ids of the datapoints by the group address they stand for. */
	private final Map<TLObject, String> _datapointIds = new HashMap<>();

	/** The time master's addresses with the id of the datapoint the controller adds for each. */
	private final Map<TLObject, String> _timeMaster = new LinkedHashMap<>();

	private TLObject _project;

	private final List<String> _notes = new ArrayList<>();

	/** The objects the notes about one are about (a group address), by the text of the note. */
	private final Map<String, TLObject> _noteSubjects = new HashMap<>();

	/** The datapoints the rules read that nobody can be asked for after a restart, also in {@link #_notes}. */
	private List<RuleReads.Problem> _readProblems = List.of();

	private String _text;

	/** The rules and schedules, with the objects their paths stem from. */
	private final RuleExport _automation = new RuleExport();

	/** The external sources and their bindings by their paths in <code>external</code>. */
	private final Map<String, TLObject> _externalSources = new HashMap<>();

	/** The objects of the project by the paths of <code>blocks</code>. */
	private final Map<String, TLObject> _blockSources = new HashMap<>();

	/**
	 * What the image cannot express of the virtual devices, and the ranges of the charts beyond the
	 * recordings of their series (haumacher/ehome #221).
	 */
	private final List<BlockInstances.Problem> _blockProblems = new ArrayList<>();

	private RuntimeImage() {
		// See build().
	}

	/**
	 * Derives the image of the given project.
	 *
	 * @param project
	 *        The project (<code>ehome.project:Project</code>).
	 * @param revision
	 *        The revision the image carries: the number of the deployment.
	 * @param generatedAt
	 *        The time of the export.
	 */
	public static RuntimeImage build(TLObject project, long revision, Instant generatedAt) {
		return build(project, revision, generatedAt, true);
	}

	/**
	 * Derives the image of the given project, with or without its rules and schedules.
	 *
	 * @param automation
	 *        Whether the image carries the rules and schedules; without, it serves to look up the
	 *        datapoints the rules see ({@link RuleExport}).
	 */
	public static RuntimeImage build(TLObject project, long revision, Instant generatedAt, boolean automation) {
		RuntimeImage result = new RuntimeImage();
		result._project = project;
		result.image(project, revision, generatedAt);
		result.settings(project);
		result.timeMasterAddresses(project);
		result.datapoints(project);
		result.locations(project);
		result.functions(project);
		result.knx(project);
		if (automation) {
			result.automation(project);
		}
		result.blocks(project);
		result.history(project);
		result.external(project);
		if (automation) {
			result.ui(project);
		}
		result.schemaVersion();
		result._text = Json.writeCompact(result._json);
		return result;
	}

	/**
	 * The image as JSON objects (maps and lists).
	 */
	public Map<String, Object> getJson() {
		return _json;
	}

	/**
	 * The source form of the image as JSON text, without whitespace ({@link Json#writeCompact(Object)}).
	 * The controller gets the binary image compiled from it ({@link #compile(String)}).
	 */
	public String getText() {
		return _text;
	}

	/**
	 * The source form of the image as UTF-8.
	 */
	public byte[] getBytes() {
		return _text.getBytes(StandardCharsets.UTF_8);
	}

	/**
	 * The binary image the controller runs (homecontrol <code>spec/runtime-image.md</code> section 9,
	 * haumacher/ehome #176), compiled from this image, which must be valid ({@link #validate()}).
	 *
	 * @param seed
	 *        The private installation key to sign with (its seed), <code>null</code> for an unsigned
	 *        image.
	 * @throws CompileException
	 *         If the image cannot be compiled.
	 */
	public byte[] compile(String seed) {
		return ImageCompiler.compile(_json, ImageCompiler.Options.signed(seed));
	}

	/**
	 * {@link #compile(String)} for a controller reading the given minor version of the format: before
	 * 1.3 without the meter flags of the histories ({@link ImageCompiler#forFormat(Map, int)},
	 * haumacher/ehome #221).
	 */
	public byte[] compile(String seed, int minor) {
		return ImageCompiler.compile(ImageCompiler.forFormat(_json, minor), ImageCompiler.Options.signed(seed));
	}

	/**
	 * The number of the project's unused functions ({@link FunctionProposal#unused(TLObject)},
	 * haumacher/ehome #98), which the image leaves out.
	 */
	public int getUnusedFunctions() {
		return _unusedFunctions;
	}

	/**
	 * What the export left out of the project, for the user.
	 */
	public List<String> getNotes() {
		return _notes;
	}

	/**
	 * The object the given note is about (a group address left out, haumacher/ehome #250);
	 * <code>null</code> for a note about the project as a whole.
	 */
	public TLObject noteSubject(String note) {
		return _noteSubjects.get(note);
	}

	private void note(ResKey key, TLObject subject) {
		String text = message(key);
		_notes.add(text);
		_noteSubjects.put(text, subject);
	}

	/**
	 * The datapoints the rules of the image read that nobody can be asked for after a restart
	 * (haumacher/ehome #216), each also a {@link #getNotes() note}; none for an image without its
	 * rules.
	 */
	public List<RuleReads.Problem> getReadProblems() {
		return _readProblems;
	}

	/**
	 * The group addresses and application datapoints the datapoints stand for, by the index of the
	 * datapoint.
	 */
	public List<TLObject> getDatapointSources() {
		return _datapointSources;
	}

	/**
	 * The functions of the project by the index of the function in the image.
	 */
	public List<TLObject> getFunctionSources() {
		return _functionSources;
	}

	/**
	 * The object of the project a path of the image leads to: the group address or application
	 * datapoint of <code>datapoints[n]...</code>, the part of a building of <code>locations[n]...</code>, the
	 * function of <code>functions[n]...</code>, the project for its settings, time master and history
	 * budget; <code>null</code> for another path.
	 */
	public TLObject elementAt(String path) {
		if (path == null) {
			return null;
		}
		if (path.startsWith("settings") || path.startsWith("knx") || path.startsWith("history")) {
			return _project;
		}
		if (path.startsWith("ui")) {
			for (String prefix = path; !prefix.isEmpty(); prefix = parent(prefix)) {
				TLObject source = _uiSources.get(prefix);
				if (source != null) {
					return source;
				}
			}
			return null;
		}
		if (path.startsWith("external")) {
			for (String prefix = path; !prefix.isEmpty(); prefix = parent(prefix)) {
				TLObject source = _externalSources.get(prefix);
				if (source != null) {
					return source;
				}
			}
			return _project;
		}
		if (path.startsWith("blocks")) {
			for (String prefix = path; !prefix.isEmpty(); prefix = parent(prefix)) {
				TLObject source = _blockSources.get(prefix);
				if (source != null) {
					return source;
				}
			}
			return null;
		}
		if (path.startsWith("rules") || path.startsWith("schedules")) {
			RuleExport.Source source = _automation.sourceAt(path);
			return source == null ? null : source.object();
		}
		Matcher matcher = INDEXED.matcher(path);
		if (!matcher.find()) {
			return null;
		}
		List<TLObject> sources = switch (matcher.group(1)) {
			case "datapoints" -> _datapointSources;
			case "locations" -> _locationSources;
			default -> _functionSources;
		};
		int index;
		try {
			index = Integer.parseInt(matcher.group(2));
		} catch (NumberFormatException ex) {
			return null;
		}
		return index < sources.size() ? sources.get(index) : null;
	}

	/**
	 * The path without its last member or index (<code>a.b[2]</code> for <code>a.b[2].c</code>),
	 * empty for a single member.
	 */
	private static String parent(String path) {
		int cut = Math.max(path.lastIndexOf('.'), path.lastIndexOf('['));
		return cut <= 0 ? "" : path.substring(0, cut);
	}

	/**
	 * Checks the image as the controller would (see {@link ImageValidator}).
	 *
	 * <p>
	 * Every refusal carries a message for the user (haumacher/ehome #116): a text that does not parse
	 * the message of the rule editor's syntax check, a refused label text of a rule, parameter,
	 * choice or schedule entry the message naming that object, its language and its length
	 * ({@link LabelLimit}); a datapoint a loader names by its id named as <code>Name (id)</code>
	 * (haumacher/ehome #118, {@link DatapointNames#names(ResKey)}).
	 * </p>
	 */
	public ImageReport validate() {
		List<RuleExport.Problem> problems = _automation.getProblems();
		ImageReport report = ImageValidator.validate(_text);
		_named.clear();
		ImageReport result = new ImageReport();
		// The texts that do not parse first; the validator's refusals of the same values (a text where
		// an expression is expected) would only repeat them.
		for (RuleExport.Problem problem : problems) {
			result.add(ImageReport.Kind.INVALID, problem.path(), problem.reason(),
				I18NConstants.RULE_SYNTAX__REASON.fill(problem.reason().replaceFirst("^malformed: ", "")));
		}
		for (BlockInstances.Problem problem : _blockProblems) {
			result.add(ImageReport.Kind.INVALID, problem.path(), problem.reason(), problem.message());
		}
		// The datapoints the loaders name by their ids by their names (haumacher/ehome #118).
		DatapointNames names = DatapointNames.of(_project);
		for (ImageReport.Refusal refusal : report.getRefusals()) {
			boolean repeated = false;
			for (RuleExport.Problem problem : problems) {
				repeated |= refusal.path().startsWith(problem.path());
			}
			for (BlockInstances.Problem problem : _blockProblems) {
				repeated |= refusal.path().startsWith(problem.path());
			}
			if (repeated) {
				continue;
			}
			ImageReport.Kind kind = report.getKind() == ImageReport.Kind.NONE ? ImageReport.Kind.INVALID : report.getKind();
			ResKey label = labelProblem(refusal.path());
			if (label != null) {
				ImageReport.Refusal named = new ImageReport.Refusal(refusal.path(), refusal.reason(), label);
				_named.add(named);
				result.add(kind, named.path(), named.reason(), named.message());
			} else {
				result.add(kind, refusal.path(), refusal.reason(), names.names(refusal.message()));
			}
		}
		for (String note : report.getNotes()) {
			result.note(note);
		}
		return result;
	}

	/**
	 * The refusals of the last {@link #validate()} whose message names their object itself.
	 */
	private final Set<ImageReport.Refusal> _named = new HashSet<>();

	/**
	 * A label text of the image the loader refused as too long, at the given path
	 * (<code>rules[0].parameters[0].label.de</code>): the message naming its object, the language and
	 * the length; <code>null</code> for another refusal.
	 */
	private ResKey labelProblem(String path) {
		Matcher matcher = LABEL_PATH.matcher(path);
		if (!matcher.matches()) {
			return null;
		}
		RuleExport.Source source = _automation.sourceAt(path);
		if (source == null || source.attribute() == null || !source.attribute().equals(LabelLimit.attribute(source.object()))) {
			return null;
		}
		return LabelLimit.problem(source.object(), matcher.group(1));
	}

	/** The path of a label text of the image, the language tag of a text of a language map in group 1. */
	private static final Pattern LABEL_PATH = Pattern.compile(".*\\.(?:name|label)(?:\\.([A-Za-z0-9-]{2,8}))?");

	/**
	 * A refusal of the last {@link #validate()} as the user reads it (haumacher/ehome #116): its
	 * message, named by the object of the project it concerns where the message does not name it
	 * itself, by its path where there is no such object.
	 */
	public ResKey describe(ImageReport.Refusal refusal) {
		ResKey message = refusal.message() != null ? refusal.message() : ResKey.text(refusal.reason());
		if (_named.contains(refusal)) {
			return message;
		}
		TLObject element = elementAt(refusal.path());
		String name = element == null ? null
			// A datapoint in a display text: Name (id), haumacher/ehome #113; another object by its
			// label and its own label (its id where it has one, Max. Helligkeit (maxHelligkeit)).
			: Pages.isGroupAddress(element) || ApplicationDatapoints.isApplicationDatapoint(element)
				? DatapointNames.name(element)
				: element instanceof ExternalBinding binding
					? (binding.getDatapoint() == null ? MetaLabelProvider.INSTANCE.getLabel(element)
						: DatapointNames.name(binding.getDatapoint()))
				: DatapointNames.format(DatapointNames.label(element), MetaLabelProvider.INSTANCE.getLabel(element));
		if (name != null && !name.isBlank()) {
			return I18NConstants.REFUSAL_OF__ELEMENT_MESSAGE.fill(name, message);
		}
		return I18NConstants.REFUSAL_AT__PATH_MESSAGE.fill(refusal.path().isEmpty() ? "(document)" : refusal.path(),
			message);
	}

	/**
	 * The texts of the rules and schedules that do not parse (they are refused by
	 * {@link #validate()}).
	 */
	public List<RuleExport.Problem> getProblems() {
		return _automation.getProblems();
	}

	/**
	 * The file name of the image of the given project: its name with the extension
	 * <code>.json</code>, without characters a file system may refuse.
	 */
	public static String fileName(TLObject project) {
		Object name = ((Project) project).getName();
		String base = name == null || name.toString().isBlank() ? String.valueOf(((Project) project).getExtId())
			: name.toString();
		return base.replaceAll("[\\\\/:*?\"<>|]", "_").trim() + ".runtime.json";
	}

	/**
	 * The file name of the binary image of the given project: as {@link #fileName(TLObject)}, with the
	 * extension <code>.bin</code>.
	 */
	public static String binaryFileName(TLObject project) {
		String json = fileName(project);
		return json.substring(0, json.length() - ".json".length()) + ".bin";
	}

	// ---- image -------------------------------------------------------------------------------

	private void image(TLObject project, long revision, Instant generatedAt) {
		Map<String, Object> image = new LinkedHashMap<>();
		image.put("schemaVersion", SCHEMA_VERSION);
		image.put("projectId", text(((Project) project).getExtId(), "project"));
		image.put("revision", Long.valueOf(revision));
		image.put("generatedAt", generatedAt.truncatedTo(ChronoUnit.SECONDS).toString());
		image.put("generator", generator());
		String name = label(((Project) project).getName());
		if (name != null) {
			image.put("name", name);
		}
		_json.put("image", image);
	}

	/**
	 * The exporting tool and its version.
	 */
	static String generator() {
		String version = RuntimeImage.class.getPackage().getImplementationVersion();
		return version == null ? "E-Home" : "E-Home " + version;
	}

	// ---- datapoints --------------------------------------------------------------------------

	private void datapoints(TLObject project) {
		List<TLObject> addresses = new ArrayList<>();
		collectAddresses(((Project) project).getGroupAddresses(), addresses);
		addresses.sort(Comparator.comparingInt(RuntimeImage::addressValue)
			.thenComparing(a -> String.valueOf(((GroupAddress) a).getName())));
		List<Object> datapoints = new ArrayList<>();
		for (TLObject address : addresses) {
			if (_timeMaster.containsKey(address)) {
				continue;
			}
			Map<String, Object> datapoint = datapoint(address);
			if (datapoint != null) {
				datapoints.add(datapoint);
				_datapointSources.add(address);
				_datapointIds.put(address, (String) datapoint.get("id"));
			}
		}
		Map<TLObject, TLObject> external = ExternalSources.bound(project);
		for (TLObject application : ApplicationDatapoints.of(project)) {
			Map<String, Object> datapoint = ApplicationDatapoints.json(application, external.containsKey(application));
			datapoints.add(datapoint);
			_datapointSources.add(application);
			_datapointIds.put(application, (String) datapoint.get("id"));
		}
		_json.put("datapoints", datapoints);
	}

	private static void collectAddresses(Object definitions, List<TLObject> result) {
		if (!(definitions instanceof Collection<?> list)) {
			return;
		}
		for (Object element : list) {
			if (!(element instanceof TLObject definition)) {
				continue;
			}
			if (isA(definition, "ehome.logical:GroupAddress")) {
				result.add(definition);
			} else {
				collectAddresses(definition instanceof GroupRange range ? range.getParts() : null, result);
			}
		}
	}

	private static int addressValue(TLObject address) {
		return ((GroupAddress) address).getAddress() instanceof GA ga ? ga.getValue() : Integer.MAX_VALUE;
	}

	private Map<String, Object> datapoint(TLObject address) {
		if (!(((GroupAddress) address).getAddress() instanceof GA ga)) {
			note(I18NConstants.NOTE_NO_ADDRESS__NAME.fill(String.valueOf(((GroupAddress) address).getName())), address);
			return null;
		}
		// The datapoint is named by the address's identifier where it has one (haumacher/ehome #130); the
		// binding carries the address.
		String knxAddress = threeLevel(ga.getValue());
		String id = GroupAddressIds.datapointId(address);
		Dpt dpt = GroupAddressTypes.effective(address);
		if (dpt == null) {
			note(I18NConstants.NOTE_NO_DATAPOINT_TYPE__ADDRESS.fill(DatapointNames.name(address)), address);
			return null;
		}
		int sub = dpt.isMainType() ? 0 : dpt.sub();
		String type = ValueTypes.valueType(dpt.main(), sub);
		if (type == null || ValueTypes.unsupported(dpt.main(), sub) != null) {
			note(I18NConstants.NOTE_UNSUPPORTED_DATAPOINT_TYPE__ADDRESS_TYPE.fill(DatapointNames.name(address), dpt.code()),
				address);
			return null;
		}

		boolean writable = DatapointSettings.writable(address);
		boolean readable = DatapointSettings.readable(address);

		Map<String, Object> result = new LinkedHashMap<>();
		result.put("id", id);
		String label = label(((GroupAddress) address).getName());
		if (label != null) {
			result.put("label", label);
		}
		result.put("type", type);
		String unit = DatapointSettings.unit(address);
		if (unit != null) {
			result.put("unit", unit);
		}
		if (readable) {
			result.put("readable", Boolean.TRUE);
		}
		if (writable) {
			result.put("writable", Boolean.TRUE);
			result.put("transmit", Boolean.TRUE);
		}
		if (DatapointSettings.readOnStart(address)) {
			result.put("readOnStart", Boolean.TRUE);
		}
		if (DatapointSettings.persist(address)) {
			result.put("persist", Boolean.TRUE);
		}
		Map<String, Object> history = HistoryConfig.json(address);
		if (history != null) {
			result.put("history", history);
		}
		Map<String, Object> knx = new LinkedHashMap<>();
		knx.put("dpt", String.format(Locale.ROOT, "%d.%03d", Integer.valueOf(dpt.main()), Integer.valueOf(sub)));
		if (writable || readable) {
			knx.put("send", knxAddress);
		} else {
			knx.put("listen", List.of(knxAddress));
		}
		result.put("knx", knx);
		// The initial value of a datapoint the controller owns (haumacher/ehome #248, schema 1.11): only
		// with persist; a text that is no value of the type as it is, which the validation refuses.
		String initial = DatapointSettings.initial(address);
		if (initial != null) {
			try {
				result.put("initial", ApplicationDatapoints.initialValue(initial, type));
			} catch (SyntaxError ex) {
				result.put("initial", initial);
			}
		}
		return result;
	}

	/**
	 * A group address in three levels (main/middle/sub), the notation of the runtime image.
	 */
	public static String threeLevel(int address) {
		return ((address >>> 11) & 0x1F) + "/" + ((address >>> 8) & 0x07) + "/" + (address & 0xFF);
	}

	// ---- locations ---------------------------------------------------------------------------

	private void locations(TLObject project) {
		List<Object> locations = new ArrayList<>();
		addLocations(((Project) project).getBuildings(), null, locations);
		_json.put("locations", locations);
	}

	private void addLocations(Object parts, String parent, List<Object> result) {
		if (!(parts instanceof Collection<?> list)) {
			return;
		}
		for (Object element : list) {
			if (!(element instanceof TLObject part)) {
				continue;
			}
			String id = locationId(part, result.size());
			Map<String, Object> location = new LinkedHashMap<>();
			location.put("id", id);
			String label = label(((BuildingDefinition) part).getName());
			location.put("label", label != null ? label : id);
			location.put("kind", locationKind(part));
			if (parent != null) {
				location.put("parent", parent);
			}
			result.add(location);
			_locationSources.add(part);
			_locationIds.put(part, id);
			addLocations(((BuildingDefinition) part).getParts(), id, result);
		}
	}

	/**
	 * The id of a location: the external ID of the part of the building (ETS writes e.g.
	 * <code>P-0563-0_BP-1</code>), reduced to the characters an id may have.
	 */
	private static String locationId(TLObject part, int index) {
		Object extId = ((BuildingDefinition) part).getExtId();
		String id = extId == null ? "" : extId.toString().replaceAll("[^A-Za-z0-9_.\\-]", "_");
		if (id.isEmpty()) {
			id = "location-" + (index + 1);
		}
		if (id.length() > 32) {
			id = id.substring(id.length() - 32);
		}
		return id;
	}

	private static String locationKind(TLObject part) {
		switch (part.tType().getName()) {
			case "Building":
				return "building";
			case "Floor":
				return "floor";
			case "Room":
				return "room";
			default:
				return "area";
		}
	}

	// ---- settings ----------------------------------------------------------------------------

	private void settings(TLObject projectObject) {
		Project project = (Project) projectObject;
		Map<String, Object> settings = new LinkedHashMap<>();
		String tz = text(project.getTimeZone());
		if (tz != null) {
			settings.put("tz", tz);
		}
		Object lat = project.getLatitude();
		Object lon = project.getLongitude();
		if (lat instanceof Number latitude && lon instanceof Number longitude) {
			Map<String, Object> location = new LinkedHashMap<>();
			location.put("lat", Double.valueOf(latitude.doubleValue()));
			location.put("lon", Double.valueOf(longitude.doubleValue()));
			if (project.getElevation() instanceof Number elevation) {
				location.put("elev", Long.valueOf(elevation.longValue()));
			}
			settings.put("location", location);
		} else if (lat != null || lon != null) {
			_notes.add(message(I18NConstants.NOTE_LOCATION_INCOMPLETE));
		}
		String ntp = text(project.getNtpServer());
		if (ntp != null) {
			settings.put("ntp", Map.of("server", ntp));
		}
		if (!settings.isEmpty()) {
			_json.put("settings", settings);
		}
	}

	// ---- time master -------------------------------------------------------------------------

	/**
	 * An address of the project's time master: the project's reference to it, its member in the
	 * image, the id of its datapoint on the controller, its main datapoint type.
	 */
	private record TimeMaster(java.util.function.Function<Project, GroupAddress> address, String member, String id,
			int mainType) {
		// A record.
	}

	private static final List<TimeMaster> TIME_MASTER = List.of(
		new TimeMaster(Project::getTimeMasterTime, "time", "knx.time", 10),
		new TimeMaster(Project::getTimeMasterDate, "date", "knx.date", 11),
		new TimeMaster(Project::getTimeMasterDateTime, "dateTime", "knx.datetime", 19));

	/**
	 * The id of the datapoint the controller adds for the given address of the project's time master
	 * (<code>knx.time</code>, <code>knx.date</code>, <code>knx.datetime</code>), <code>null</code> if
	 * the address is none of them.
	 */
	public static String timeMasterId(TLObject project, TLObject address) {
		for (TimeMaster member : TIME_MASTER) {
			if (member.address().apply((Project) project) == address) {
				return member.id();
			}
		}
		return null;
	}

	private void timeMasterAddresses(TLObject project) {
		for (TimeMaster member : TIME_MASTER) {
			if (member.address().apply((Project) project) instanceof TLObject address) {
				_timeMaster.putIfAbsent(address, member.id());
			}
		}
	}

	private void knx(TLObject projectObject) {
		Project project = (Project) projectObject;
		Map<String, Object> timeMaster = new LinkedHashMap<>();
		for (TimeMaster member : TIME_MASTER) {
			if (!(member.address().apply(project) instanceof GroupAddress address)) {
				continue;
			}
			if (!(address.getAddress() instanceof GA ga)) {
				note(I18NConstants.NOTE_NO_ADDRESS__NAME.fill(String.valueOf(address.getName())), address);
				continue;
			}
			Dpt dpt = GroupAddressTypes.effective(address);
			if (dpt != null && dpt.main() != member.mainType()) {
				note(I18NConstants.NOTE_TIME_MASTER_TYPE__ADDRESS_TYPE_EXPECTED.fill(
					DatapointNames.name(address), dpt.code(), member.mainType() + ".001"), address);
			}
			timeMaster.put(member.member(), threeLevel(ga.getValue()));
		}
		if (timeMaster.isEmpty()) {
			return;
		}
		Object interval = project.getTimeMasterInterval();
		timeMaster.put("interval", Long.valueOf(interval instanceof Number number ? number.longValue() : 600));
		timeMaster.put("atMidnight", Boolean.valueOf(!Boolean.FALSE.equals(project.getTimeMasterAtMidnight())));
		timeMaster.put("onSynchronized", Boolean.valueOf(!Boolean.FALSE.equals(project.getTimeMasterOnSynchronized())));
		_json.put("knx", Map.of("timeMaster", timeMaster));
	}

	// ---- functions ---------------------------------------------------------------------------

	private void functions(TLObject project) {
		List<TLObject> functions = FunctionProposal.functions(project);
		if (functions.isEmpty()) {
			return;
		}
		Set<String> ids = new HashSet<>();
		for (TLObject function : functions) {
			Object identifier = ((Function) function).getIdentifier();
			if (identifier != null && !identifier.toString().isBlank()) {
				ids.add(identifier.toString());
			}
		}
		List<Object> result = new ArrayList<>();
		for (TLObject object : functions) {
			Function function = (Function) object;
			if (FunctionProposal.unused(function)) {
				// Not linked by a group address (haumacher/ehome #98): nothing to operate on the controller.
				_unusedFunctions++;
				continue;
			}
			String kind = FunctionProposal.kind(function);
			Map<String, Object> entry = new LinkedHashMap<>();
			Object identifier = function.getIdentifier();
			entry.put("id", identifier != null && !identifier.toString().isBlank() ? identifier.toString()
				: FunctionProposal.uniqueIdentifier(String.valueOf(text(function.getNameKey())), ids));
			Object label = labels(function.getNameKey());
			entry.put("label", label != null ? label : entry.get("id"));
			if (kind != null) {
				entry.put("kind", kind);
			}
			if (function.getRoom() instanceof TLObject room && _locationIds.containsKey(room)) {
				entry.put("room", _locationIds.get(room));
			}
			Map<String, Object> roles = new LinkedHashMap<>();
			for (String role : FunctionKinds.roles(kind)) {
				if (function.tValueByName(role) instanceof TLObject bound) {
					String datapoint = datapointId(bound);
					if (datapoint != null) {
						roles.put(role, datapoint);
					}
				}
			}
			String unit = text(function.getUnit());
			// The unit of the main role; of a dimmer the one of its level command (its switching command has none).
			for (String role : FunctionKinds.requiredRoles(kind)) {
				if (unit == null && roles.get(role) != null) {
					unit = DatapointSettings.unit((TLObject) function.tValueByName(role));
				}
			}
			if (unit != null) {
				entry.put("unit", unit);
			}
			if ("scene".equals(kind) && function.getScene() instanceof Number scene) {
				entry.put("scene", Long.valueOf(scene.longValue()));
			}
			if ("button".equals(kind) && zigbeeAction(roles.get("press"))) {
				entry.put("presses", ACTION_PRESSES);
			}
			entry.put("datapoints", roles);
			result.add(entry);
			_functionSources.add(function);
			_functionIds.put(function, (String) entry.get("id"));
		}
		if (!result.isEmpty()) {
			_json.put("functions", result);
		}
	}

	/**
	 * Whether the datapoint of the image with the id is an enumeration bound to a Zigbee client cluster
	 * (the action of a remote), the press of a button with {@link #ACTION_PRESSES}.
	 */
	private boolean zigbeeAction(Object id) {
		if (id == null || !(_json.get("datapoints") instanceof List<?> datapoints)) {
			return false;
		}
		for (Object item : datapoints) {
			if (item instanceof Map<?, ?> datapoint && id.equals(datapoint.get("id"))) {
				return ValueTypes.ENUMERATION.equals(datapoint.get("type"))
					&& datapoint.get("zigbee") instanceof Map<?, ?> zigbee && Boolean.TRUE.equals(zigbee.get("client"));
			}
		}
		return false;
	}

	/**
	 * The id of the datapoint a role of a function refers to in the image (haumacher/ehome #61): for
	 * an application datapoint its id; for a group address the datapoint's, the controller's datapoint
	 * of a time master address, else its identifier or the address in three levels (which the
	 * controller then refuses as unknown, naming the function).
	 */
	private String datapointId(TLObject datapoint) {
		if (BlockInstances.isBlockDatapoint(datapoint)) {
			return BlockInstances.imageId(datapoint);
		}
		if (ApplicationDatapoints.isApplicationDatapoint(datapoint)) {
			return ApplicationDatapoints.id(datapoint);
		}
		String id = _timeMaster.get(datapoint);
		if (id == null) {
			id = _datapointIds.get(datapoint);
		}
		if (id == null) {
			id = GroupAddressIds.datapointId(datapoint);
		}
		return id;
	}

	// ---- schedules and rules -----------------------------------------------------------------

	private void automation(TLObject project) {
		List<Object> schedules = _automation.schedules(project);
		if (schedules != null) {
			_json.put("schedules", schedules);
		}
		List<Object> rules = _automation.rules(project);
		if (rules != null) {
			_json.put("rules", rules);
			_json.put("rules", normalized(rules, schedules));
			// The datapoints the rules read that nobody can be asked for after a restart (haumacher/ehome #216).
			_readProblems = RuleReads.problems(project, rules);
			for (RuleReads.Problem problem : _readProblems) {
				_notes.add(message(problem.message()));
			}
		}
	}

	/**
	 * The rules with their expressions in the normalized form of spec/rules.md 4.8 (an integer literal
	 * partnering an enumeration as an enumeration literal), as the controller's loader normalizes
	 * them; unchanged when the loader refuses them (the validation reports why).
	 */
	private List<Object> normalized(List<Object> rules, List<Object> schedules) {
		ImageValidator.Directory directory = ImageValidator.directory(Json.write(_json));
		Set<String> ids = new HashSet<>();
		if (schedules != null) {
			for (Object entry : schedules) {
				if (entry instanceof Map<?, ?> map && map.get("id") instanceof String id) {
					ids.add(id);
				}
			}
		}
		try {
			return RuleLoader.normalized(rules, directory, new RuleLoader.ScheduleDirectory() {
				@Override
				public boolean hasSchedule(String id) {
					return ids.contains(id);
				}

				@Override
				public boolean ownsOutput(String datapoint) {
					return directory.ownsOutput(datapoint);
				}

				@Override
				public boolean technologyReads(String datapoint) {
					return directory.technologyReads(datapoint);
				}
			});
		} catch (RuleLoader.LoadException ex) {
			return rules;
		}
	}

	// ---- blocks ------------------------------------------------------------------------------

	/**
	 * The virtual devices (haumacher/ehome #75, homecontrol spec/blocks.md 4), after the rules; their
	 * bindings name any datapoint of the image, the mirrors of other blocks included.
	 */
	private void blocks(TLObject project) {
		List<Object> blocks = BlockInstances.json(project, this::anyDatapointId, _blockProblems, _blockSources);
		if (blocks != null) {
			_json.put("blocks", blocks);
			outputConflicts(project, blocks);
		}
	}

	/** The id of any datapoint of the project in the image, <code>null</code> for none. */
	private String anyDatapointId(TLObject datapoint) {
		if (BlockInstances.isBlockDatapoint(datapoint) || ApplicationDatapoints.isApplicationDatapoint(datapoint)
			|| _timeMaster.containsKey(datapoint) || _datapointIds.containsKey(datapoint)) {
			return datapointId(datapoint);
		}
		return Pages.imageId(datapoint);
	}

	/**
	 * The conflicts of the block outputs the project knows and the controller cannot: an output bound
	 * to a group address a KNX object sends on (a refusal), an output a rule writes too (a note,
	 * homecontrol spec/blocks.md B14).
	 */
	private void outputConflicts(TLObject project, List<Object> blocks) {
		List<TLObject> instances = BlockInstances.of(project);
		Map<String, String> ruleWrites = new HashMap<>();
		if (_json.get("rules") instanceof List<?> rules) {
			for (Object rule : rules) {
				if (rule instanceof Map<?, ?> map && map.get("id") instanceof String id) {
					collectWrites(map, id, ruleWrites);
				}
			}
		}
		for (int b = 0; b < blocks.size() && b < instances.size(); b++) {
			TLObject instance = instances.get(b);
			if (!(((Map<?, ?>) blocks.get(b)).get("outputs") instanceof Map<?, ?> outputs)) {
				continue;
			}
			String blockName = text(((BlockInstance) instance).getNameKey()) + " (" + BlockInstances.identifier(instance) + ")";
			for (Map.Entry<?, ?> output : outputs.entrySet()) {
				String port = (String) output.getKey();
				String datapoint = (String) output.getValue();
				TLObject portObject = BlockInstances.port(instance, port);
				List<TLObject> bound = portObject == null ? List.of() : BlockInstances.bound(portObject);
				TLObject target = bound.isEmpty() ? null : bound.get(0);
				if (target != null && isA(target, "ehome.logical:GroupAddress")) {
					String sender = DatapointSettings.sender(target);
					if (sender != null) {
						_blockProblems.add(new BlockInstances.Problem("blocks[" + b + "].outputs." + port,
							I18NConstants.BLOCK_OUTPUT_SENT_BY_OBJECT__BLOCK_PORT_ADDRESS_OBJECT.fill(blockName, port,
								DatapointNames.name(target), sender)));
					}
				}
				String rule = ruleWrites.get(datapoint);
				if (rule != null) {
					_notes.add(message(I18NConstants.NOTE_BLOCK_OUTPUT_WRITTEN_BY_RULE__BLOCK_PORT_DATAPOINT_RULE.fill(blockName,
						port, target != null ? DatapointNames.name(target) : datapoint, rule)));
				}
			}
		}
	}

	/** The datapoints the write actions in the JSON of a rule write, with the rule's id. */
	private static void collectWrites(Object json, String rule, Map<String, String> result) {
		if (json instanceof Map<?, ?> map) {
			if ("write".equals(map.get("kind")) && map.get("datapoint") instanceof String datapoint) {
				result.putIfAbsent(datapoint, rule);
			}
			for (Object value : map.values()) {
				collectWrites(value, rule, result);
			}
		} else if (json instanceof List<?> list) {
			for (Object value : list) {
				collectWrites(value, rule, result);
			}
		}
	}

	// ---- control pages -----------------------------------------------------------------------

	private void ui(TLObject project) {
		Set<String> parameters = new HashSet<>();
		for (RuleLoader.ParameterDatapoint datapoint : RuleLoader.parameterDatapoints(_json.get("rules"))) {
			parameters.add(datapoint.name());
		}
		for (String id : Schedule.timeDatapointIds(_json.get("schedules"))) {
			parameters.add(Schedule.timeDatapointName(id));
		}
		PageExport export = new PageExport(new PageExport.Targets() {
			@Override
			public String functionId(TLObject function) {
				return _functionIds.get(function);
			}

			@Override
			public String datapointId(TLObject datapoint) {
				if (BlockInstances.isBlockDatapoint(datapoint)) {
					return BlockInstances.hasMirror(datapoint) ? BlockInstances.imageId(datapoint) : null;
				}
				if (Pages.isRuleParameter(datapoint) || Pages.isRuleState(datapoint) || Pages.isTimeSchedule(datapoint)) {
					String id = Pages.imageId(datapoint);
					return parameters.contains(id) ? id : null;
				}
				String id = _timeMaster.get(datapoint);
				return id != null ? id : _datapointIds.get(datapoint);
			}

			@Override
			public String enabledId(TLObject rule) {
				String id = Pages.imageId(rule);
				return parameters.contains(id) ? id : null;
			}
		}, _notes, _blockProblems);
		List<Object> pages = export.pages(project);
		if (pages != null) {
			Map<String, Object> ui = new LinkedHashMap<>();
			ui.put("pages", pages);
			_json.put("ui", ui);
			_uiSources.putAll(export.getSources());
		}
	}

	/**
	 * The schema the image is written in: the oldest whose members it uses
	 * ({@link #SCHEMA_VERSION_PERSISTED_INITIAL}, {@link #SCHEMA_VERSION_METER},
	 * {@link #SCHEMA_VERSION_INITIAL_VALUES},
	 * {@link #SCHEMA_VERSION_ANONYMOUS_PAGES}), so an image without them stays the image it was.
	 */
	@SuppressWarnings("unchecked")
	private void schemaVersion() {
		int minor = ImageCompiler.formatMinor(_json);
		String version;
		if (minor >= 4) {
			version = SCHEMA_VERSION_PERSISTED_INITIAL;
		} else if (minor >= 3 || ImageCompiler.usesRanges13(_json)) {
			version = SCHEMA_VERSION_METER;
		} else if (minor == 2) {
			version = SCHEMA_VERSION_INITIAL_VALUES;
		} else if (minor == 1) {
			version = SCHEMA_VERSION_ANONYMOUS_PAGES;
		} else {
			return;
		}
		((Map<String, Object>) _json.get("image")).put("schemaVersion", version);
	}

	// ---- history -----------------------------------------------------------------------------

	private void history(TLObject project) {
		if (((Project) project).getHistoryBudget() instanceof Number budget) {

			_json.put("history", Map.of("budget", Long.valueOf(budget.longValue())));
		}
	}

	// ---- external values ---------------------------------------------------------------------

	/**
	 * The external sources (haumacher/ehome #252, {@link ExternalSources#json(TLObject)}), with the
	 * objects their paths stand for.
	 */
	private void external(TLObject project) {
		Map<String, Object> external = ExternalSources.json(project);
		if (external == null) {
			return;
		}
		_json.put("external", external);
		List<TLObject> sources = ExternalSources.of(project);
		for (int s = 0; s < sources.size(); s++) {
			TLObject source = sources.get(s);
			String path = "external.sources[" + s + "]";
			_externalSources.put(path, source);
			List<TLObject> bindings = ExternalSources.bindings(source);
			for (int b = 0; b < bindings.size(); b++) {
				_externalSources.put(path + ".bindings[" + b + "]", bindings.get(b));
			}
		}
	}

	// ---- texts -------------------------------------------------------------------------------

	/**
	 * A label of at most 63 bytes without control characters, <code>null</code> for an empty one.
	 */
	private static String label(Object value) {
		if (value == null) {
			return null;
		}
		String text = value.toString().replaceAll("\\p{Cntrl}", " ").trim();
		if (text.isEmpty()) {
			return null;
		}
		return truncate(text, ImageValidator.MAX_NAME);
	}

	/**
	 * A label of the image from a multilingual text: the map of its languages (<code>de</code>,
	 * <code>en</code>) to its texts, each a {@link #label(Object) label}, in the order of the
	 * languages; a plain text as {@link #label(Object) label}; <code>null</code> for none.
	 */
	static Object labels(Object value) {
		if (value instanceof LiteralKey literal) {
			Map<String, String> result = new TreeMap<>();
			for (Map.Entry<Locale, String> entry : literal.getTranslations().entrySet()) {
				String text = label(entry.getValue());
				if (text != null) {
					result.putIfAbsent(entry.getKey().getLanguage(), text);
				}
			}
			return result.isEmpty() ? null : result;
		}
		return label(text(value));
	}

	private static String text(Object value) {
		if (value instanceof ResKey key) {
			return text(com.top_logic.util.Resources.getInstance().getString(key, null));
		}
		return value == null || value.toString().isBlank() ? null : value.toString().trim();
	}

	private static String text(Object value, String fallback) {
		String text = label(value);
		return text == null ? fallback : text;
	}

	/**
	 * The longest beginning of the text with at most the given number of bytes in UTF-8.
	 */
	static String truncate(String text, int maxBytes) {
		if (text.getBytes(StandardCharsets.UTF_8).length <= maxBytes) {
			return text;
		}
		int end = 0;
		int bytes = 0;
		while (end < text.length()) {
			int codePoint = text.codePointAt(end);
			int length = new String(Character.toChars(codePoint)).getBytes(StandardCharsets.UTF_8).length;
			if (bytes + length > maxBytes) {
				break;
			}
			bytes += length;
			end += Character.charCount(codePoint);
		}
		return text.substring(0, end);
	}

	private static String message(ResKey key) {
		return com.top_logic.util.Resources.getInstance().getString(key);
	}

	private static boolean isA(TLObject obj, String typeName) {
		return ExtIds.isA(obj, typeName);
	}

}
