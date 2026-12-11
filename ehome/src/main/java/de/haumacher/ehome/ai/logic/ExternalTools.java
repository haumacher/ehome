/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.ehome.ai.logic;

import static de.haumacher.ehome.ai.logic.LogicSupport.answer;
import static de.haumacher.ehome.ai.logic.LogicSupport.failure;
import static de.haumacher.ehome.ai.logic.LogicSupport.id;
import static de.haumacher.ehome.ai.logic.LogicSupport.project;
import static de.haumacher.ehome.ai.logic.LogicSupport.saved;
import static de.haumacher.ehome.ai.logic.LogicSupport.writeDenied;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.top_logic.basic.CalledByReflection;
import com.top_logic.basic.util.ResKey;
import com.top_logic.model.TLObject;
import com.top_logic.ai.core.agent.ToolContext;
import com.top_logic.ai.core.tools.refusal.ApplicationRefusals;
import com.top_logic.ai.core.tools.refusal.messages.Reason;
import com.top_logic.ai.tool.api.P;
import com.top_logic.ai.tool.api.ToolGroups;
import com.top_logic.ai.tool.api.ToolMethod;
import com.top_logic.ai.tool.api.ToolMode;
import com.top_logic.ai.tool.api.ToolResult;

import de.haumacher.ehome.ai.CommitMessages;
import de.haumacher.ehome.ai.I18NConstants;
import de.haumacher.ehome.ai.logic.LogicSupport.Outcome;
import de.haumacher.ehome.model.project.Project;
import de.haumacher.ehome.model.runtime.ApplicationDatapoint;
import de.haumacher.ehome.model.runtime.EhomeRuntimeFactory;
import de.haumacher.ehome.model.runtime.ExternalBinding;
import de.haumacher.ehome.model.runtime.ExternalSource;
import de.haumacher.ehome.model.runtime.ExternalSourceKind;
import de.haumacher.ehome.model.runtime.OpenMeteoVariable;
import de.haumacher.ehome.runtime.ApplicationDatapoints;
import de.haumacher.ehome.runtime.DatapointNames;
import de.haumacher.ehome.runtime.ExternalSources;
import de.haumacher.ehome.runtime.ExternalSources.Variable;

/**
 * The assistant's tools for the external sources of a project (haumacher/ehome #252, homecontrol
 * <code>spec/external-values.md</code>): reading them, saving one, deleting some.
 *
 * <p>
 * A source is described as the runtime image describes it (the member <code>external</code>,
 * {@link ExternalSources#json(TLObject)}): <code>id</code>, <code>preset</code> or <code>url</code>,
 * <code>interval</code> and the <code>bindings</code>, each with the id of the application datapoint
 * it feeds and the <code>variable</code> of the preset or the JSON <code>path</code>. Every field is
 * checked as the view checks it ({@link ExternalSources#problem(TLObject, String, Object)}, what the
 * controller would refuse); the view saves a half-done source with the problem shown, a tool refuses
 * it and saves nothing.
 * </p>
 */
public class ExternalTools {

	private static final String SOURCE_FORMAT = "A source is {\"id\": \"weather\", \"preset\": \"open-meteo\" | \"url\":"
		+ " \"https://...\", \"interval\": seconds (300..86400, default 900), \"bindings\": [{\"datapoint\": id of an"
		+ " application datapoint, \"variable\": a variable of the preset | \"path\": where the value is in the JSON"
		+ " response (current.temperature_2m, [0].value), \"scale\"?, \"offset\"?, \"unit\"?}]}: the preset open-meteo"
		+ " is the weather forecast for the controller's location (no URL, no key); a URL of its own answers a GET"
		+ " with JSON, {lat} and {lon} in it stand for the controller's location. The value fed is number x scale"
		+ " + offset. A fed datapoint is an application datapoint that is not writable, of a type the value fits,"
		+ " fed by no other binding and no schedule entry.";

	/**
	 * The external sources of a project.
	 */
	@ToolMethod(description = "Lists the external sources of an E-Home project: HTTP JSON sources the controller"
		+ " fetches periodically (the weather forecast for its location, a URL of the user's own) and the"
		+ " application datapoints each one feeds, with what the controller would refuse of them. Also lists the"
		+ " variables of the preset open-meteo (with the datapoint types they feed and their units) and the limits"
		+ " of the controller. Rules read a fed datapoint like any other. " + SOURCE_FORMAT,
		mode = ToolMode.READ, group = ToolGroups.DATA_READ)
	public ToolResult externalSources(
			@P("The project, or any object of it") TLObject project) {
		TLObject owner = project(project);
		if (owner == null) {
			return failure("'" + id(project) + "' belongs to no project.");
		}
		Map<String, Object> result = new LinkedHashMap<>();
		List<Object> sources = new ArrayList<>();
		for (TLObject source : ExternalSources.of(owner)) {
			Map<String, Object> entry = new LinkedHashMap<>();
			entry.put("object", id(source));
			entry.putAll(describe(source));
			List<Object> problems = json(problems(source));
			if (!problems.isEmpty()) {
				entry.put("problems", problems);
			}
			sources.add(entry);
		}
		result.put("sources", sources);
		List<Object> variables = new ArrayList<>();
		for (Variable variable : ExternalSources.OPEN_METEO) {
			Map<String, Object> entry = new LinkedHashMap<>();
			entry.put("variable", variable.name());
			entry.put("unit", variable.unit());
			entry.put("types", variable.types());
			variables.add(entry);
		}
		result.put("presetVariables", variables);
		Map<String, Object> limits = new LinkedHashMap<>();
		limits.put("sources", Integer.valueOf(ExternalSources.MAX_SOURCES));
		limits.put("bindingsOfAllSources", Integer.valueOf(ExternalSources.MAX_BINDINGS));
		limits.put("interval", ExternalSources.MIN_INTERVAL + ".." + ExternalSources.MAX_INTERVAL);
		limits.put("feedableTypes", ExternalSources.FEEDABLE);
		result.put("limits", limits);
		return answer(sources.isEmpty() ? "The project has no external source." : "The external sources:", result);
	}

	/**
	 * A source as the image describes it, with the names of the datapoints.
	 */
	private static Map<String, Object> describe(TLObject source) {
		ExternalSource typed = (ExternalSource) source;
		boolean preset = ExternalSources.isPreset(source);
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("id", typed.getIdentifier());
		if (preset) {
			result.put("preset", ExternalSources.PRESET_OPEN_METEO);
		} else {
			result.put("url", typed.getUrl());
		}
		result.put("interval", Long.valueOf(ExternalSources.interval(source)));
		List<Object> bindings = new ArrayList<>();
		for (TLObject binding : ExternalSources.bindings(source)) {
			ExternalBinding b = (ExternalBinding) binding;
			Map<String, Object> item = new LinkedHashMap<>();
			ApplicationDatapoint datapoint = b.getDatapoint();
			item.put("datapoint", datapoint == null ? null : ApplicationDatapoints.id(datapoint));
			if (datapoint != null) {
				item.put("datapointName", DatapointNames.name(datapoint));
				item.put("datapointType", ApplicationDatapoints.valueType(datapoint));
			}
			if (preset) {
				Variable variable = ExternalSources.variable(b.getVariable());
				item.put("variable", variable == null ? null : variable.name());
			} else {
				item.put("path", b.getPath());
			}
			if (b.getScale() != null) {
				item.put("scale", b.getScale());
			}
			if (b.getOffset() != null) {
				item.put("offset", b.getOffset());
			}
			if (b.getUnit() != null && !b.getUnit().isBlank()) {
				item.put("unit", b.getUnit());
			}
			bindings.add(item);
		}
		result.put("bindings", bindings);
		return result;
	}

	/**
	 * A problem of a field of a source or binding.
	 *
	 * @param field
	 *        Where: the source, the binding and the field.
	 * @param message
	 *        What the controller would refuse.
	 */
	private record Problem(String field, ResKey message) {
		// A record.
	}

	/**
	 * What the controller would refuse of the source and its bindings, as the fields of the view show it.
	 */
	private static List<Problem> problems(TLObject source) {
		ExternalSource typed = (ExternalSource) source;
		String where = "source " + typed.getIdentifier();
		List<Problem> result = new ArrayList<>();
		String identifier = typed.getIdentifier();
		add(result, where, "id", identifier == null || identifier.isBlank() ? ExternalSources.idProblem("").message()
			: ExternalSources.problem(source, "identifier", identifier));
		add(result, where, "url", ExternalSources.problem(source, "url", typed.getUrl()));
		add(result, where, "interval",
			ExternalSources.problem(source, "interval", Long.valueOf(ExternalSources.interval(source))));
		add(result, where, "bindings", ExternalSources.problem(source, "bindings", typed.getBindings()));
		int index = 0;
		for (TLObject binding : ExternalSources.bindings(source)) {
			ExternalBinding b = (ExternalBinding) binding;
			String at = where + " / binding " + (++index);
			add(result, at, "datapoint", b.getDatapoint() == null
				? de.haumacher.ehome.runtime.I18NConstants.EXTERNAL_DATAPOINT_MISSING
				: ExternalSources.problem(binding, "datapoint", b.getDatapoint()));
			add(result, at, "variable", ExternalSources.problem(binding, "variable", b.getVariable()));
			add(result, at, "path", ExternalSources.problem(binding, "path", b.getPath()));
			add(result, at, "scale", ExternalSources.problem(binding, "scale", b.getScale()));
			add(result, at, "unit", ExternalSources.problem(binding, "unit", b.getUnit()));
		}
		return result;
	}

	private static void add(List<Problem> problems, String where, String field, ResKey problem) {
		if (problem != null) {
			problems.add(new Problem(where + " / " + field, problem));
		}
	}

	private static List<Object> json(List<Problem> problems) {
		List<Object> result = new ArrayList<>();
		for (Problem problem : problems) {
			Map<String, Object> entry = new LinkedHashMap<>();
			entry.put("field", problem.field());
			entry.put("problem", LogicSupport.text(problem.message()));
			result.add(entry);
		}
		return result;
	}

	private static List<Reason> reasons(List<Problem> problems) {
		List<Reason> result = new ArrayList<>();
		for (Problem problem : problems) {
			result.add(ApplicationRefusals.reason(problem.message()).setAttribute(problem.field()));
		}
		return result;
	}

	// ---- saving ------------------------------------------------------------------------------

	/**
	 * The commit message of {@link #saveExternalSource(ToolContext, TLObject, Map, TLObject, Boolean)}.
	 */
	@CalledByReflection
	ResKey saveExternalSourceMessage(ToolContext context, TLObject project, Map<String, Object> source,
			TLObject replaces, Boolean dryRun) {
		Object name = source == null ? null : source.get("id");
		return I18NConstants.COMMIT_EXTERNAL_SOURCE_SAVED__PROJECT_SOURCE.fill(CommitMessages.label(project(project)),
			name instanceof String text ? CommitMessages.text(text) : "?");
	}

	/**
	 * Creates or replaces an external source.
	 */
	@ToolMethod(description = "Creates or changes an external source of an E-Home project, as the view"
		+ " \"External values\" does: a source whose id the project has (or the source named by 'replaces', also"
		+ " to rename it) is replaced whole with its bindings; any other is added. Every field is checked as the"
		+ " controller checks it; if anything would be refused, nothing is saved and the problems are answered."
		+ " The application datapoints to feed must exist (saveAutomation creates them: not writable, of a type"
		+ " the value fits, e.g. real for a temperature). With dryRun=true only the check runs. Saving never"
		+ " deploys: the controller fetches the source after the next deployment, the installer's command. "
		+ SOURCE_FORMAT + " " + LogicSupport.REFUSALS,
		mode = ToolMode.DATA_WRITE, group = ToolGroups.DATA_WRITE, dryRun = "dryRun",
		commitMessage = "saveExternalSourceMessage")
	public ToolResult saveExternalSource(ToolContext context,
			@P("The project, or any object of it") TLObject project,
			@P("The source: {\"id\", \"preset\" | \"url\", \"interval\"?, \"bindings\"}") Map<String, Object> source,
			@P(value = "An external source of the project to replace, when its id changes", required = false)
			TLObject replaces,
			@P(value = "true to only check", required = false) Boolean dryRun) {
		TLObject owner = project(project);
		if (owner == null) {
			return failure("'" + id(project) + "' belongs to no project. Nothing was saved.");
		}
		if (replaces != null && (!(replaces instanceof ExternalSource) || project(replaces) != owner)) {
			return LogicSupport.wrongKind("replaces", replaces, "an external source of the project");
		}
		if (source == null || !(source.get("id") instanceof String identifier) || identifier.isBlank()) {
			return failure("The source needs an 'id'. Nothing was saved.");
		}
		for (String key : source.keySet()) {
			if (!List.of("id", "preset", "url", "interval", "bindings").contains(key)) {
				return failure("Unknown member '" + key + "' of the source; it has id, preset, url, interval and"
					+ " bindings. Nothing was saved.");
			}
		}
		boolean preset = source.get("url") == null;
		if (preset == (source.get("preset") == null)) {
			return failure("A source has either \"preset\": \"open-meteo\" or a \"url\". Nothing was saved.");
		}
		if (preset && !ExternalSources.PRESET_OPEN_METEO.equals(source.get("preset"))) {
			return failure("The only preset is \"open-meteo\". Nothing was saved.");
		}
		if (!preset && !(source.get("url") instanceof String)) {
			return failure("'url' must be a text. Nothing was saved.");
		}
		Object interval = source.get("interval");
		if (interval != null && !(interval instanceof Number)) {
			return failure("'interval' must be a number of seconds. Nothing was saved.");
		}
		if (!(source.get("bindings") instanceof List<?> bindings) || bindings.isEmpty()) {
			return failure("A source needs 'bindings': the application datapoints it feeds. Nothing was saved.");
		}
		boolean dry = Boolean.TRUE.equals(dryRun);
		String id = identifier.trim();
		return LogicSupport.perform(context, owner, dry, () -> {
			List<Reason> errors = new ArrayList<>();
			Project typedProject = (Project) owner;
			ExternalSource target = (ExternalSource) replaces;
			if (target == null) {
				for (TLObject existing : ExternalSources.of(owner)) {
					if (id.equals(((ExternalSource) existing).getIdentifier())) {
						target = (ExternalSource) existing;
					}
				}
			}
			boolean created = target == null;
			if (created) {
				target = EhomeRuntimeFactory.getInstance().createExternalSource();
				typedProject.addExternalSource(target);
			} else {
				for (TLObject old : ExternalSources.bindings(target)) {
					old.tDelete();
				}
			}
			target.setIdentifier(id);
			target.setKind(preset ? ExternalSourceKind.openMeteoClassifier() : ExternalSourceKind.urlClassifier());
			target.setUrl(preset ? null : ((String) source.get("url")).trim());
			target.setInterval(interval instanceof Number number ? Integer.valueOf(number.intValue())
				: Integer.valueOf(ExternalSources.DEFAULT_INTERVAL));
			List<ExternalBinding> fedBy = new ArrayList<>();
			int index = 0;
			for (Object element : bindings) {
				String at = "binding " + (++index);
				ExternalBinding binding = binding(owner, element, preset, at, errors);
				if (binding != null) {
					fedBy.add(binding);
				}
			}
			target.setBindings(fedBy);
			if (!errors.isEmpty()) {
				return Outcome.refused(errors);
			}
			errors.addAll(reasons(problems(target)));
			if (!errors.isEmpty()) {
				return Outcome.refused(errors);
			}
			Map<String, Object> data = new LinkedHashMap<>();
			if (!dry) {
				data.put("object", id(target));
			}
			data.putAll(describe(target));
			String sentence = dry ? (created ? "The source can be created." : "The source can be replaced.")
				: (created ? "Created." : "Replaced.");
			return Outcome.done(sentence + " The controller fetches it after the next deployment (the installer's"
				+ " command in the runtime image view).", data);
		});
	}

	private static ExternalBinding binding(TLObject project, Object element, boolean preset, String at,
			List<Reason> errors) {
		if (!(element instanceof Map<?, ?> json)) {
			errors.add(reason(at, "Each binding is an object {\"datapoint\": ..., ...}, got: " + element + "."));
			return null;
		}
		for (Object key : json.keySet()) {
			if (!List.of("datapoint", "variable", "path", "scale", "offset", "unit").contains(key)) {
				errors.add(reason(at, "Unknown member '" + key + "'; a binding has datapoint, variable (preset), path"
					+ " (url), scale, offset and unit."));
				return null;
			}
		}
		Object datapointId = json.get("datapoint");
		TLObject datapoint = null;
		for (TLObject candidate : ApplicationDatapoints.of(project)) {
			if (ApplicationDatapoints.id(candidate).equals(datapointId)) {
				datapoint = candidate;
			}
		}
		if (datapoint == null) {
			errors.add(reason(at, "'" + datapointId + "' is no application datapoint of the project. A source feeds"
				+ " application datapoints only; create it first (saveAutomation)."));
			return null;
		}
		ExternalBinding result = EhomeRuntimeFactory.getInstance().createExternalBinding();
		result.setDatapoint((ApplicationDatapoint) datapoint);
		if (preset) {
			if (json.get("path") != null) {
				errors.add(reason(at, "A binding of the preset names a 'variable', not a 'path'."));
			}
			Variable variable = ExternalSources.variable(String.valueOf(json.get("variable")));
			if (variable == null) {
				List<String> names = new ArrayList<>();
				for (Variable known : ExternalSources.OPEN_METEO) {
					names.add(known.name());
				}
				errors.add(reason(at, "Unknown variable '" + json.get("variable") + "' of the preset; the variables are "
					+ names + "."));
			} else {
				result.setVariable(OpenMeteoVariable.type().getClassifier(variable.classifier()));
			}
		} else {
			if (json.get("variable") != null) {
				errors.add(reason(at, "A binding of a URL names a 'path', not a 'variable'."));
			}
			if (json.get("path") instanceof String path) {
				result.setPath(path.trim());
			}
		}
		Double scale = number(json.get("scale"), at, "scale", errors);
		Double offset = number(json.get("offset"), at, "offset", errors);
		result.setScale(scale);
		result.setOffset(offset);
		if (json.get("unit") != null) {
			if (json.get("unit") instanceof String unit) {
				result.setUnit(unit.isBlank() ? null : unit.trim());
			} else {
				errors.add(reason(at + " / unit", "'unit' must be a text."));
			}
		}
		return result;
	}

	private static Double number(Object value, String at, String field, List<Reason> errors) {
		if (value == null) {
			return null;
		}
		if (value instanceof Number number) {
			return Double.valueOf(number.doubleValue());
		}
		errors.add(reason(at + " / " + field, "'" + field + "' must be a number."));
		return null;
	}

	private static Reason reason(String where, String text) {
		return ApplicationRefusals.reason(text).setAttribute(where);
	}

	// ---- deleting ----------------------------------------------------------------------------

	/**
	 * The commit message of {@link #deleteExternalSources(ToolContext, List, Boolean)}.
	 */
	@CalledByReflection
	ResKey deleteExternalSourcesMessage(ToolContext context, List<TLObject> sources, Boolean dryRun) {
		TLObject owner = sources == null || sources.isEmpty() || sources.get(0) == null || !sources.get(0).tValid()
			? null : project(sources.get(0));
		return I18NConstants.COMMIT_EXTERNAL_SOURCES_DELETED__PROJECT_SOURCES.fill(CommitMessages.label(owner),
			CommitMessages.labels(sources));
	}

	/**
	 * Deletes external sources.
	 */
	@ToolMethod(description = "Deletes external sources of an E-Home project with their bindings. The application"
		+ " datapoints they fed stay; after the next deployment nothing feeds them, and they keep their initial"
		+ " or last persisted value. With dryRun=true it only answers which datapoints would no longer be fed.",
		mode = ToolMode.DATA_WRITE, group = ToolGroups.DATA_WRITE, dryRun = "dryRun",
		commitMessage = "deleteExternalSourcesMessage")
	public ToolResult deleteExternalSources(ToolContext context,
			@P("The external sources (ehome.runtime:ExternalSource) to delete") List<TLObject> sources,
			@P(value = "true to only answer what they feed", required = false) Boolean dryRun) {
		if (sources == null || sources.isEmpty()) {
			return failure("'sources' is empty. Nothing was deleted.");
		}
		TLObject owner = project(sources.get(0));
		List<Object> report = new ArrayList<>();
		for (TLObject source : sources) {
			if (!(source instanceof ExternalSource typed)) {
				return LogicSupport.wrongKind("sources", source, "an external source");
			}
			if (project(source) != owner) {
				return failure("The sources belong to different projects. Nothing was deleted.");
			}
			Map<String, Object> entry = new LinkedHashMap<>();
			entry.put("source", typed.getIdentifier());
			List<String> fed = new ArrayList<>();
			for (TLObject binding : ExternalSources.bindings(source)) {
				ApplicationDatapoint datapoint = ((ExternalBinding) binding).getDatapoint();
				if (datapoint != null) {
					fed.add(DatapointNames.name(datapoint));
				}
			}
			entry.put("noLongerFed", fed);
			report.add(entry);
		}
		if (Boolean.TRUE.equals(dryRun)) {
			return answer("Dry run, nothing was deleted:", report);
		}
		ToolResult denied = writeDenied(context, owner);
		if (denied != null) {
			return denied;
		}
		for (TLObject source : sources) {
			if (source.tValid()) {
				source.tDelete();
			}
		}
		return answer("Deleted. " + saved(context), report);
	}

}
