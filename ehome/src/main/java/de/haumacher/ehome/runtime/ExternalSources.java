/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.ehome.runtime;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.top_logic.basic.util.ResKey;
import com.top_logic.model.TLClassifier;
import com.top_logic.model.TLFormObjectBase;
import com.top_logic.model.TLObject;

import de.haumacher.ehome.model.project.Project;
import de.haumacher.ehome.model.runtime.ApplicationDatapoint;
import de.haumacher.ehome.model.runtime.ExternalBinding;
import de.haumacher.ehome.model.runtime.ExternalSource;
import de.haumacher.ehome.model.runtime.ExternalSourceKind;
import de.haumacher.ehome.model.runtime.ScheduleEntry;

/**
 * The external sources of a project (<code>ehome.runtime:ExternalSource</code>, haumacher/ehome
 * #252, homecontrol <code>spec/external-values.md</code>): HTTP JSON services the controller fetches,
 * whose values feed application datapoints.
 *
 * <p>
 * A source is the preset <code>open-meteo</code> (the weather forecast for the controller's location;
 * its bindings name a variable of the preset, {@link #OPEN_METEO}) or a URL of its own (its bindings
 * name a JSON path); it is fetched every <code>interval</code> seconds. In the image it is a source of
 * the member <code>external</code> ({@link #json(TLObject)}), in the order of the project; the
 * datapoints it feeds are owned by the controller's external values: the image declares them without
 * <code>virtual</code> and without an initial value (a value is known after the first fetch, or
 * persisted from before a restart).
 * </p>
 *
 * <p>
 * The checks of the specification, which the controller makes when it configures the sources, are
 * {@link #idProblem(String)}, {@link #urlProblem(String)}, {@link #pathProblem(String)},
 * {@link #intervalProblem(long)} and {@link #types(Variable)}; the validation of the image
 * ({@link ImageValidator}) and the checks of the fields ({@link #problem(TLObject, String, Object)})
 * use them.
 * </p>
 */
public final class ExternalSources {

	/** The name of the preset of the weather forecast in the image. */
	public static final String PRESET_OPEN_METEO = "open-meteo";

	/** The most sources of an image. */
	public static final int MAX_SOURCES = 8;

	/** The most bindings of all sources together. */
	public static final int MAX_BINDINGS = 32;

	/** The longest id of a source. */
	public static final int MAX_ID = 15;

	/** The longest URL in bytes, with the location filled in. */
	public static final int MAX_URL = 383;

	/** The longest JSON path in bytes. */
	public static final int MAX_PATH = 63;

	/** The longest unit in bytes. */
	public static final int MAX_UNIT = 15;

	/** The shortest interval in seconds (the services' rate limits). */
	public static final int MIN_INTERVAL = 300;

	/** The longest interval in seconds. */
	public static final int MAX_INTERVAL = 86400;

	/** The interval of a source that names none. */
	public static final int DEFAULT_INTERVAL = 900;

	/** The longest text a placeholder <code>{lat}</code> or <code>{lon}</code> becomes (<code>-180.00</code>). */
	private static final int PLACEHOLDER_WIDTH = 7;

	/** The value types an external value feeds. */
	public static final List<String> FEEDABLE = List.of(ValueTypes.REAL, ValueTypes.SIGNED, ValueTypes.UNSIGNED,
		ValueTypes.ENUMERATION, ValueTypes.BOOLEAN, ValueTypes.STRING);

	private static final List<String> REAL = List.of(ValueTypes.REAL);

	private static final List<String> REAL_OR_UNSIGNED = List.of(ValueTypes.REAL, ValueTypes.UNSIGNED);

	/**
	 * A variable of the preset <code>open-meteo</code>.
	 *
	 * @param name
	 *        Its name in the image (<code>cloud_cover</code>).
	 * @param classifier
	 *        The classifier of <code>ehome.runtime:OpenMeteoVariable</code> standing for it.
	 * @param path
	 *        Where the controller finds it in the response.
	 * @param unit
	 *        Its unit, the default of a binding.
	 * @param types
	 *        The value types of the datapoints it feeds.
	 */
	public record Variable(String name, String classifier, String path, String unit, List<String> types) {
		// Value only.
	}

	/** The variables of the preset <code>open-meteo</code> (homecontrol spec/external-values.md). */
	public static final List<Variable> OPEN_METEO = List.of(
		new Variable("temperature", "temperature", "current.temperature_2m", "°C", REAL),
		new Variable("apparent_temperature", "apparentTemperature", "current.apparent_temperature", "°C", REAL),
		new Variable("humidity", "humidity", "current.relative_humidity_2m", "%", REAL_OR_UNSIGNED),
		new Variable("precipitation", "precipitation", "current.precipitation", "mm", REAL),
		new Variable("rain", "rain", "current.rain", "mm", REAL),
		new Variable("wind_speed", "windSpeed", "current.wind_speed_10m", "m/s", REAL),
		new Variable("wind_direction", "windDirection", "current.wind_direction_10m", "°", REAL_OR_UNSIGNED),
		new Variable("cloud_cover", "cloudCover", "current.cloud_cover", "%", REAL_OR_UNSIGNED),
		new Variable("pressure", "pressure", "current.pressure_msl", "hPa", REAL),
		new Variable("weather_code", "weatherCode", "current.weather_code", "WMO",
			List.of(ValueTypes.ENUMERATION, ValueTypes.UNSIGNED)),
		new Variable("temperature_1h", "temperature1h", "hourly.temperature_2m[1]", "°C", REAL),
		new Variable("temperature_3h", "temperature3h", "hourly.temperature_2m[3]", "°C", REAL),
		new Variable("temperature_6h", "temperature6h", "hourly.temperature_2m[6]", "°C", REAL),
		new Variable("precipitation_1h", "precipitation1h", "hourly.precipitation[1]", "mm", REAL),
		new Variable("precipitation_3h", "precipitation3h", "hourly.precipitation[3]", "mm", REAL),
		new Variable("precipitation_6h", "precipitation6h", "hourly.precipitation[6]", "mm", REAL));

	/**
	 * Why a value is refused: the reason in English as the controller gives it, and the sentence for
	 * the user.
	 */
	public record Problem(String reason, ResKey message) {
		// Value only.
	}

	private ExternalSources() {
		// Static only.
	}

	// ---- the preset --------------------------------------------------------------------------

	/**
	 * The variable of the preset by its name in the image, <code>null</code> for none.
	 */
	public static Variable variable(String name) {
		for (Variable variable : OPEN_METEO) {
			if (variable.name().equals(name)) {
				return variable;
			}
		}
		return null;
	}

	/**
	 * The variable of the preset a classifier of <code>ehome.runtime:OpenMeteoVariable</code> stands
	 * for, <code>null</code> for none.
	 */
	public static Variable variable(TLClassifier classifier) {
		if (classifier == null) {
			return null;
		}
		for (Variable variable : OPEN_METEO) {
			if (variable.classifier().equals(classifier.getName())) {
				return variable;
			}
		}
		return null;
	}

	/**
	 * The value types of the datapoints a binding feeds: of a variable of the preset its own, of a JSON
	 * path ({@code null}) every type an external value feeds ({@link #FEEDABLE}).
	 */
	public static List<String> types(Variable variable) {
		return variable == null ? FEEDABLE : variable.types();
	}

	// ---- the checks of the specification ------------------------------------------------------

	/**
	 * Why the text is no id of a source: 1..15 characters of <code>A-Z a-z 0-9 . _ -</code>;
	 * <code>null</code> if it is one.
	 */
	public static Problem idProblem(String id) {
		if (id == null || id.isEmpty() || id.length() > MAX_ID || !id.matches("[A-Za-z0-9._-]+")) {
			String text = id == null ? "" : id;
			return new Problem("the id must be 1..15 characters of [A-Za-z0-9._-]",
				I18NConstants.EXTERNAL_ID_INVALID__ID.fill(text));
		}
		return null;
	}

	/**
	 * Why the text is no URL of a source (homecontrol <code>core/src/external_values.cpp</code>,
	 * <code>url_valid</code>): <code>http://</code> or <code>https://</code>, a host, no space, quote,
	 * backslash, control or non-ASCII character, no placeholder but <code>{lat}</code> and
	 * <code>{lon}</code>, at most 383 bytes with the location filled in; <code>null</code> if it is
	 * one.
	 */
	public static Problem urlProblem(String url) {
		if (url == null || url.isEmpty()) {
			return new Problem("a source has a url or a preset", I18NConstants.EXTERNAL_URL_MISSING);
		}
		String rest;
		if (url.startsWith("https://")) {
			rest = url.substring(8);
		} else if (url.startsWith("http://")) {
			rest = url.substring(7);
		} else {
			return new Problem("URL refused: not an http:// or https:// URL", I18NConstants.EXTERNAL_URL_SCHEME);
		}
		if (rest.isEmpty() || "/:?{".indexOf(rest.charAt(0)) >= 0) {
			return new Problem("URL refused: no host", I18NConstants.EXTERNAL_URL_HOST);
		}
		int expanded = 0;
		for (int n = 0; n < url.length(); n++) {
			char c = url.charAt(n);
			if (c <= 0x20 || c >= 0x7f || c == '"' || c == '\\') {
				return new Problem("URL refused: a space, quote, backslash, control or non-ASCII character",
					I18NConstants.EXTERNAL_URL_CHARACTER);
			}
			if (c == '{') {
				if (!url.startsWith("{lat}", n) && !url.startsWith("{lon}", n)) {
					return new Problem("URL refused: an unknown placeholder (only {lat} and {lon})",
						I18NConstants.EXTERNAL_URL_PLACEHOLDER__PLACEHOLDERS.fill("{lat}, {lon}"));
				}
				expanded += PLACEHOLDER_WIDTH;
				n += 4;
				continue;
			}
			if (c == '}') {
				return new Problem("URL refused: a '}' without a placeholder",
					I18NConstants.EXTERNAL_URL_PLACEHOLDER__PLACEHOLDERS.fill("{lat}, {lon}"));
			}
			expanded++;
		}
		if (expanded > MAX_URL) {
			return new Problem("URL refused: longer than " + MAX_URL + " bytes when filled",
				I18NConstants.EXTERNAL_URL_LENGTH__MAX.fill(Integer.valueOf(MAX_URL)));
		}
		return null;
	}

	/**
	 * Why the text is no JSON path of a binding (homecontrol <code>external_path_valid</code>): member
	 * names separated by <code>.</code>, array indexes as <code>[n]</code>, at most 63 bytes;
	 * <code>null</code> if it is one.
	 */
	public static Problem pathProblem(String path) {
		if (path == null || path.isEmpty()) {
			return new Problem("\"path\" is missing", I18NConstants.EXTERNAL_PATH_MISSING);
		}
		if (path.getBytes(StandardCharsets.UTF_8).length > MAX_PATH) {
			return new Problem("path refused: path longer than 63 bytes", I18NConstants.EXTERNAL_PATH_LENGTH);
		}
		int p = 0;
		int end = path.length();
		while (true) {
			if (path.charAt(p) == '[') {
				p++;
				int digits = 0;
				while (p < end && Character.isDigit(path.charAt(p)) && path.charAt(p) < 0x80) {
					p++;
					digits++;
				}
				if (digits == 0 || digits > 5 || p >= end || path.charAt(p) != ']') {
					return new Problem("path refused: an index must be [0]..[99999]", I18NConstants.EXTERNAL_PATH_INDEX);
				}
				p++;
			} else {
				int n = 0;
				while (p < end && path.charAt(p) != '.' && path.charAt(p) != '[') {
					char c = path.charAt(p);
					if (c <= 0x20 || c == 0x7f || c == ']' || c == '"' || c == '\\') {
						return new Problem("path refused: a member name with a space, quote, backslash, ']' or control character",
							I18NConstants.EXTERNAL_PATH_NAME);
					}
					p++;
					n++;
				}
				if (n == 0) {
					return new Problem("path refused: an empty member name", I18NConstants.EXTERNAL_PATH_NAME);
				}
			}
			if (p >= end) {
				return null;
			}
			if (path.charAt(p) == '.') {
				p++;
				if (p >= end || path.charAt(p) == '.' || path.charAt(p) == '[') {
					return new Problem("path refused: an empty member name", I18NConstants.EXTERNAL_PATH_NAME);
				}
			} else if (path.charAt(p) != '[') {
				return new Problem("path refused: ']' must be followed by '.', '[' or the end",
					I18NConstants.EXTERNAL_PATH_AFTER_INDEX);
			}
		}
	}

	/**
	 * Why the number of seconds is no interval of a source (300..86400); <code>null</code> if it is
	 * one.
	 */
	public static Problem intervalProblem(long seconds) {
		if (seconds < MIN_INTERVAL || seconds > MAX_INTERVAL) {
			return new Problem("interval " + seconds + " s outside " + MIN_INTERVAL + ".." + MAX_INTERVAL + " s",
				I18NConstants.EXTERNAL_INTERVAL__MIN_MAX.fill(Integer.valueOf(MIN_INTERVAL), Integer.valueOf(MAX_INTERVAL)));
		}
		return null;
	}

	/**
	 * Why the text is no unit of a binding (at most 15 bytes without control characters);
	 * <code>null</code> if it is one or empty.
	 */
	public static Problem unitProblem(String unit) {
		if (unit == null || unit.isEmpty()) {
			return null;
		}
		if (unit.getBytes(StandardCharsets.UTF_8).length > MAX_UNIT || unit.matches(".*\\p{Cntrl}.*")) {
			return new Problem("\"unit\" must be a string of at most 15 bytes", I18NConstants.INVALID_UNIT);
		}
		return null;
	}

	// ---- the project -------------------------------------------------------------------------

	/**
	 * The external sources of the project, in their order.
	 */
	public static List<TLObject> of(TLObject project) {
		return RuleExport.objects(((Project) project).getExternalSources());
	}

	/**
	 * The bindings of the source, in their order.
	 */
	public static List<TLObject> bindings(TLObject source) {
		return RuleExport.objects(((ExternalSource) source).getBindings());
	}

	/**
	 * The interval of the source in seconds; {@link #DEFAULT_INTERVAL} while it has none.
	 */
	public static long interval(TLObject source) {
		// The mandatory attribute's getter fails on a missing value.
		return source.tValueByName(ExternalSource.INTERVAL_ATTR) instanceof Number number ? number.longValue()
			: DEFAULT_INTERVAL;
	}

	/**
	 * Whether the source is the preset of the weather forecast (also while it has no kind).
	 */
	public static boolean isPreset(TLObject source) {
		TLClassifier kind = ((ExternalSource) source).getKind();
		return kind == null || !ExternalSourceKind.URL_CLASSIFIER.equals(kind.getName());
	}

	/**
	 * The bindings of the project's sources by the datapoint they feed (the first binding of a
	 * datapoint bound twice).
	 */
	public static Map<TLObject, TLObject> bound(TLObject project) {
		Map<TLObject, TLObject> result = new IdentityHashMap<>();
		for (TLObject source : of(project)) {
			for (TLObject binding : bindings(source)) {
				ApplicationDatapoint datapoint = ((ExternalBinding) binding).getDatapoint();
				if (datapoint != null) {
					result.putIfAbsent(datapoint, binding);
				}
			}
		}
		return result;
	}

	/**
	 * The binding feeding the application datapoint, <code>null</code> for none.
	 */
	public static TLObject bindingOf(TLObject datapoint) {
		TLObject stored = datapoint == null ? null : stored(datapoint);
		TLObject project = stored == null || !stored.tValid() ? null : stored.tContainer();
		return project instanceof Project ? bound(project).get(stored) : null;
	}

	/**
	 * What a binding feeds its datapoint with, for the user: the id of its source and its weather
	 * variable or JSON path.
	 */
	public static String describe(TLObject binding) {
		TLObject source = binding.tContainer();
		ExternalBinding typed = (ExternalBinding) binding;
		String what;
		if (source != null && isPreset(source)) {
			Variable variable = variable(typed.getVariable());
			what = variable == null ? "?" : variable.name();
		} else {
			what = typed.getPath() == null ? "?" : typed.getPath();
		}
		String id = source == null ? null : ((ExternalSource) source).getIdentifier();
		return com.top_logic.util.Resources.getInstance()
			.getString(I18NConstants.BINDING_EXTERNAL__SOURCE_VALUE.fill(id == null ? "?" : id, what));
	}

	/**
	 * The member <code>external</code> of the image of the project (homecontrol
	 * <code>spec/external-values.md</code>), <code>null</code> for a project without sources.
	 *
	 * <p>
	 * A source of the preset with <code>preset</code> and each binding with its <code>variable</code>;
	 * a source of a URL with <code>url</code> and each binding with its <code>path</code>; the
	 * interval always (900 where none is set); <code>scale</code>, <code>offset</code> and
	 * <code>unit</code> of a binding where set. A binding without a datapoint names the empty id, a
	 * missing URL, path or variable is the empty text: the validation refuses them at their place.
	 * </p>
	 */
	public static Map<String, Object> json(TLObject project) {
		List<TLObject> sources = of(project);
		if (sources.isEmpty()) {
			return null;
		}
		List<Object> list = new ArrayList<>();
		for (TLObject source : sources) {
			ExternalSource typed = (ExternalSource) source;
			boolean preset = isPreset(source);
			Map<String, Object> json = new LinkedHashMap<>();
			json.put("id", typed.getIdentifier() == null ? "" : typed.getIdentifier().trim());
			if (preset) {
				json.put("preset", PRESET_OPEN_METEO);
			} else {
				json.put("url", typed.getUrl() == null ? "" : typed.getUrl().trim());
			}
			json.put("interval", Long.valueOf(interval(source)));
			List<Object> bindings = new ArrayList<>();
			for (TLObject binding : bindings(source)) {
				ExternalBinding b = (ExternalBinding) binding;
				Map<String, Object> item = new LinkedHashMap<>();
				String id = b.getDatapoint() == null ? null : ApplicationDatapoints.id(b.getDatapoint());
				item.put("datapoint", id == null ? "" : id);
				if (preset) {
					Variable variable = variable(b.getVariable());
					item.put("variable", variable == null ? "" : variable.name());
				} else {
					item.put("path", b.getPath() == null ? "" : b.getPath().trim());
				}
				if (b.getScale() != null) {
					item.put("scale", b.getScale());
				}
				if (b.getOffset() != null) {
					item.put("offset", b.getOffset());
				}
				if (b.getUnit() != null && !b.getUnit().isBlank()) {
					item.put("unit", b.getUnit().trim());
				}
				bindings.add(item);
			}
			json.put("bindings", bindings);
			list.add(json);
		}
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("sources", list);
		return result;
	}

	// ---- the fields --------------------------------------------------------------------------

	/**
	 * The stored object a form edits (the object itself where it is no form's).
	 */
	private static TLObject stored(TLObject obj) {
		return obj instanceof TLFormObjectBase form ? form.getEditedObject() : obj;
	}

	/**
	 * The source of a binding (in a form, of the binding the form edits), <code>null</code> for none.
	 */
	public static ExternalSource source(TLObject binding) {
		TLObject stored = stored(binding);
		TLObject container = stored == null ? null : stored.tContainer();
		return container instanceof ExternalSource source ? source : null;
	}

	/**
	 * The kind of the source of a binding, <code>null</code> for none.
	 */
	public static TLClassifier kind(TLObject binding) {
		ExternalSource source = source(binding);
		return source == null ? null : source.getKind();
	}

	/**
	 * The project of a source or binding, <code>null</code> for none.
	 */
	private static Project project(TLObject obj) {
		TLObject current = stored(obj);
		while (current != null && !(current instanceof Project)) {
			current = current.tContainer();
		}
		return (Project) current;
	}

	/**
	 * The application datapoints a binding may feed: the project's, but those bound to a Zigbee
	 * function.
	 */
	public static List<TLObject> datapointOptions(TLObject binding) {
		Project project = project(binding);
		if (project == null) {
			return List.of();
		}
		List<TLObject> result = new ArrayList<>();
		for (TLObject datapoint : ApplicationDatapoints.of(project)) {
			if (((ApplicationDatapoint) datapoint).getZigbeeFunction() == null) {
				result.add(datapoint);
			}
		}
		return result;
	}

	/**
	 * Why the value of the given field of a source or binding would be refused by the controller;
	 * <code>null</code> if it would not.
	 *
	 * @param obj
	 *        The source or binding, in a form the form's object (whose other fields are the ones the
	 *        form shows).
	 * @param attribute
	 *        The name of the field.
	 * @param value
	 *        The value of the field.
	 */
	public static ResKey problem(TLObject obj, String attribute, Object value) {
		if (obj instanceof ExternalSource source) {
			return sourceProblem(source, attribute, value);
		}
		if (obj instanceof ExternalBinding binding) {
			return bindingProblem(binding, attribute, value);
		}
		return null;
	}

	private static ResKey sourceProblem(ExternalSource source, String attribute, Object value) {
		switch (attribute) {
			case "identifier": {
				if (value == null || value.toString().isBlank()) {
					return null;
				}
				String id = value.toString().trim();
				Problem problem = idProblem(id);
				if (problem != null) {
					return problem.message();
				}
				Project project = project(source);
				if (project == null) {
					return null;
				}
				TLObject self = stored(source);
				List<TLObject> sources = of(project);
				for (TLObject other : sources) {
					if (other != self && id.equals(((ExternalSource) other).getIdentifier())) {
						return I18NConstants.EXTERNAL_ID_DUPLICATE__ID.fill(id);
					}
				}
				int position = sources.indexOf(self);
				if (sources.size() > MAX_SOURCES && (position < 0 || position >= MAX_SOURCES)) {
					return I18NConstants.EXTERNAL_TOO_MANY_SOURCES__COUNT_MAX.fill(Integer.valueOf(sources.size()),
						Integer.valueOf(MAX_SOURCES));
				}
				// The bindings are no field of the source's form: their count is told here.
				return sourceProblem(source, "bindings", source.getBindings());
			}
			case "url": {
				TLClassifier kind = source.getKind();
				if (kind == null || !ExternalSourceKind.URL_CLASSIFIER.equals(kind.getName())) {
					return null;
				}
				Problem problem = urlProblem(value == null ? null : value.toString().trim());
				return problem == null ? null : problem.message();
			}
			case "interval": {
				if (!(value instanceof Number number)) {
					return null;
				}
				Problem problem = intervalProblem(number.longValue());
				return problem == null ? null : problem.message();
			}
			case "bindings": {
				List<?> bindings = value instanceof java.util.Collection<?> list ? new ArrayList<>(list) : List.of();
				if (bindings.isEmpty()) {
					return I18NConstants.EXTERNAL_NO_BINDINGS;
				}
				Project project = project(source);
				if (project == null) {
					return null;
				}
				int total = 0;
				TLObject self = stored(source);
				for (TLObject other : of(project)) {
					total += other == self ? bindings.size() : bindings(other).size();
				}
				if (total > MAX_BINDINGS) {
					return I18NConstants.EXTERNAL_TOO_MANY_BINDINGS__COUNT_MAX.fill(Integer.valueOf(total),
						Integer.valueOf(MAX_BINDINGS));
				}
				return null;
			}
			default:
				return null;
		}
	}

	private static ResKey bindingProblem(ExternalBinding binding, String attribute, Object value) {
		ExternalSource source = source(binding);
		boolean preset = source == null || isPreset(source);
		switch (attribute) {
			case "datapoint":
				return value instanceof ApplicationDatapoint datapoint ? datapointProblem(binding, datapoint, preset) : null;
			case "variable":
				return preset && value == null ? I18NConstants.EXTERNAL_VARIABLE_MISSING : null;
			case "path": {
				if (preset) {
					return null;
				}
				Problem problem = pathProblem(value == null ? null : value.toString().trim());
				return problem == null ? null : problem.message();
			}
			case "scale":
				return value instanceof Number number && (number.doubleValue() == 0 || !Double.isFinite(number.doubleValue()))
					? I18NConstants.EXTERNAL_SCALE_ZERO : null;
			case "unit": {
				Problem problem = unitProblem(value == null ? null : value.toString().trim());
				return problem == null ? null : problem.message();
			}
			default:
				return null;
		}
	}

	/**
	 * Why the binding cannot feed the datapoint: a type the value does not fit, a datapoint another
	 * binding feeds, a writable one, one of a Zigbee function or the output of a schedule entry.
	 */
	private static ResKey datapointProblem(ExternalBinding binding, ApplicationDatapoint datapoint, boolean preset) {
		String name = DatapointNames.name(datapoint);
		String type = ApplicationDatapoints.valueType(datapoint);
		List<String> types = preset ? (binding.getVariable() == null ? FEEDABLE : types(variable(binding.getVariable())))
			: FEEDABLE;
		if (!types.contains(type)) {
			return I18NConstants.EXTERNAL_DATAPOINT_TYPE__DATAPOINT_TYPE_TYPES.fill(name, type, String.join(", ", types));
		}
		if (datapoint.getZigbeeFunction() != null) {
			return I18NConstants.EXTERNAL_DATAPOINT_ZIGBEE__DATAPOINT.fill(name);
		}
		if (datapoint.getWritable()) {
			return I18NConstants.EXTERNAL_DATAPOINT_WRITABLE__DATAPOINT.fill(name);
		}
		Project project = project(binding);
		if (project == null) {
			return null;
		}
		for (TLObject entry : RuleExport.objects(project.getSchedules())) {
			if (((ScheduleEntry) entry).getOutput() == datapoint) {
				return I18NConstants.EXTERNAL_DATAPOINT_SCHEDULE__DATAPOINT.fill(name);
			}
		}
		TLObject self = stored(binding);
		for (TLObject source : of(project)) {
			for (TLObject other : bindings(source)) {
				if (other != self && ((ExternalBinding) other).getDatapoint() == datapoint) {
					return I18NConstants.EXTERNAL_DATAPOINT_TWICE__DATAPOINT.fill(name);
				}
			}
		}
		return null;
	}

}
