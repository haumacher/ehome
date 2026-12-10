/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.ehome.runtime;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntSupplier;

import com.top_logic.basic.config.PolymorphicConfiguration;
import com.top_logic.basic.config.SimpleInstantiationContext;
import com.top_logic.basic.util.ResKey;
import com.top_logic.layout.provider.MetaLabelProvider;
import com.top_logic.layout.view.navigation.DisplayTargetService;
import com.top_logic.model.ModelKind;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLReference;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.TLConstraints;
import com.top_logic.model.annotate.util.ConstraintCheck;
import com.top_logic.util.Resources;

import de.haumacher.ehome.model.logical.GroupAddress;
import de.haumacher.ehome.model.project.Project;
import de.haumacher.ehome.programming.GroupAddressConnections;

/**
 * The open points of a project (haumacher/ehome #247): every problem the project has, in one list,
 * each with the changes that remove it.
 *
 * <p>
 * A {@link Point} is about an object of the project and is one of
 * </p>
 * <ul>
 * <li>a refusal of the project's runtime image, as the controller would refuse it
 * ({@link RuntimeImage#validate()}, its message as {@link RuntimeImage#describe(ImageReport.Refusal)}
 * gives it);</li>
 * <li>a warning at a field of a runtime object of the project (a rule and its parts, a schedule
 * entry, a function, a page and its parts, an application datapoint, a block and its parts): the
 * check of the field the object's own page shows as a warning (a {@link ConstraintCheck} of the type
 * {@link ConstraintCheck.ConstraintType#WARNING}), with the same message;</li>
 * <li>a datapoint a rule reads that nobody can be asked for after a restart ({@link RuleReads},
 * haumacher/ehome #216), a warning with the datapoint, the objects meant and the cause;</li>
 * <li>a note of the image build (what the export left out), about the group address it names where
 * it names one (haumacher/ehome #250).</li>
 * </ul>
 * <p>
 * A refusal at an object that has warnings at its fields is not listed again: the loader stops at
 * the first refused rule, and the warnings of the fields name the same refusals at their fields.
 * </p>
 *
 * <p>
 * A point carries its {@link Fix fixes}: each one change that removes it, with a label naming exactly
 * what it changes, and of a {@link FixKind kind}. The source of the point decides which fixes it
 * offers ({@link RuleReads.Problem#fixes()}); a point without a determinate fix has none. The user
 * applies a fix to the points selected ({@link #apply(Collection, Object)}): the one fix chosen of a
 * single point, or of a kind of fix, applied to each selected point offering exactly one fix of that
 * kind; nothing is applied to a point that is not selected, nor without the user's choice.
 * </p>
 *
 * <p>
 * The points are computed once per state of the project's data and reader ({@link ImageCache}): one
 * build of the project's full image with its check, the field checks of its runtime objects and the
 * read problems the build computes; no other project is read.
 * </p>
 */
public final class OpenPoints {

	/**
	 * What a point is.
	 */
	public enum Kind {
		/** The controller would refuse the image. */
		REFUSAL,
		/** A warning at a field, or a datapoint read that nobody can be asked for. */
		WARNING,
		/** A note of the image build. */
		NOTE;

		/**
		 * The name of the kind for the user.
		 */
		public ResKey label() {
			switch (this) {
				case REFUSAL:
					return I18NConstants.OPEN_POINT_REFUSAL;
				case WARNING:
					return I18NConstants.OPEN_POINT_WARNING;
				default:
					return I18NConstants.OPEN_POINT_NOTE;
			}
		}
	}

	/**
	 * A kind of change removing a point, applicable to several points at once, each with its own
	 * {@link Fix}.
	 *
	 * @param id
	 *        The identifier of the kind, unique among the kinds.
	 * @param label
	 *        What a fix of the kind does, for the user.
	 */
	public record FixKind(String id, ResKey label) {
		// A record.
	}

	/**
	 * A change removing a point.
	 *
	 * @param kind
	 *        The kind of the change.
	 * @param label
	 *        What exactly the change does, for the user.
	 * @param change
	 *        Makes the change, in a transaction; the number of objects changed (0 where the data no
	 *        longer needs it).
	 */
	public record Fix(FixKind kind, ResKey label, IntSupplier change) {

		/**
		 * Makes the change. Must run in a transaction.
		 *
		 * @return The number of objects changed.
		 */
		public int apply() {
			return change.getAsInt();
		}
	}

	/**
	 * An open point of a project.
	 *
	 * @param kind
	 *        What the point is.
	 * @param object
	 *        The object of the project the point is about.
	 * @param field
	 *        The field of the object the point is at; <code>null</code> for the object as a whole.
	 * @param message
	 *        The message, the same the object's page shows.
	 * @param datapoint
	 *        The datapoint the point is about (a read problem); <code>null</code> for none.
	 * @param connections
	 *        The connections of the objects of devices the point is about
	 *        (<code>ehome.physical:Connection</code>).
	 * @param cause
	 *        Why the point is there, in short; <code>null</code> where the message alone says it.
	 * @param fixes
	 *        The changes removing the point.
	 */
	public record Point(Kind kind, TLObject object, TLStructuredTypePart field, ResKey message, TLObject datapoint,
			List<TLObject> connections, ResKey cause, List<Fix> fixes) {

		/**
		 * The fixes of the given kind.
		 */
		public List<Fix> fixes(FixKind fixKind) {
			List<Fix> result = new ArrayList<>();
			for (Fix fix : fixes) {
				if (fix.kind().id().equals(fixKind.id())) {
					result.add(fix);
				}
			}
			return result;
		}

		/**
		 * Whether the point is about the given object or a part of it.
		 */
		public boolean isAbout(TLObject obj) {
			for (TLObject node = object; node != null; node = node.tContainer()) {
				if (node == obj) {
					return true;
				}
			}
			return false;
		}
	}

	/** The key of the points among the values derived from an {@link ImageCache.Entry}. */
	private static final String KEY = OpenPoints.class.getName();

	/** The key of a point in a row ({@link #rows(List)}): the point itself. */
	public static final String ROW_POINT = "point";

	private OpenPoints() {
		// Static only.
	}

	/**
	 * The open points of the project, computed once per state of the data and reader.
	 */
	public static List<Point> points(TLObject project) {
		if (project == null || !project.tValid()) {
			return List.of();
		}
		return ImageCache.get(project).derived(KEY, entry -> compute(project));
	}

	/**
	 * The open points about the given object of a project or its parts (the points of a rule).
	 */
	public static List<Point> pointsOf(TLObject obj) {
		if (obj == null || !obj.tValid()) {
			return List.of();
		}
		List<Point> result = new ArrayList<>();
		for (Point point : points(RuntimeFunctions.project(obj))) {
			if (point.isAbout(obj)) {
				result.add(point);
			}
		}
		return result;
	}

	private static List<Point> compute(TLObject project) {
		RuntimeImage image = RuntimeImage.build(project, 0, Instant.EPOCH, true);
		ImageReport report = image.validate();

		List<Point> warnings = warnings(project);
		Set<TLObject> warned = new HashSet<>();
		for (Point warning : warnings) {
			warned.add(warning.object());
		}

		List<Point> result = new ArrayList<>();
		for (ImageReport.Refusal refusal : report.getRefusals()) {
			TLObject element = image.elementAt(refusal.path());
			if (element != null && warned.contains(element)) {
				continue;
			}
			result.add(new Point(Kind.REFUSAL, element == null ? project : element, null, image.describe(refusal),
				null, List.of(), null, List.of()));
		}
		result.addAll(warnings);

		List<Point> reads = new ArrayList<>();
		Set<String> readTexts = new HashSet<>();
		Resources resources = Resources.getInstance();
		for (RuleReads.Problem problem : image.getReadProblems()) {
			readTexts.add(resources.getString(problem.message()));
			reads.add(new Point(Kind.WARNING, problem.rule(), null, problem.message(), problem.address(),
				problem.connections(), cause(problem.cause()), problem.fixes()));
		}
		reads.sort(BY_DEVICE);
		result.addAll(reads);

		List<String> notes = new ArrayList<>(image.getNotes());
		notes.addAll(report.getNotes());
		for (String note : notes) {
			if (!readTexts.contains(note)) {
				// A note about a group address is about it (haumacher/ehome #250).
				TLObject subject = image.noteSubject(note);
				result.add(new Point(Kind.NOTE, subject == null ? project : subject, null, ResKey.text(note),
					subject instanceof GroupAddress ? subject : null, List.of(), null, List.of()));
			}
		}
		return Collections.unmodifiableList(result);
	}

	/**
	 * The warnings at the fields of the runtime objects of the project and their parts, and of its
	 * group addresses (the initial value of one the controller does not keep, haumacher/ehome #248).
	 */
	private static List<Point> warnings(TLObject project) {
		Project typed = (Project) project;
		List<TLObject> roots = new ArrayList<>(RuntimeFunctions.groupAddresses(project));
		roots.addAll(typed.getRules());
		roots.addAll(typed.getSchedules());
		roots.addAll(typed.getFunctions());
		roots.addAll(typed.getPages());
		roots.addAll(typed.getApplicationDatapoints());
		roots.addAll(typed.getBlocks());
		List<Point> result = new ArrayList<>();
		Map<TLStructuredTypePart, List<ConstraintCheck>> checks = new HashMap<>();
		for (TLObject root : roots) {
			warnings(root, checks, result);
		}
		return result;
	}

	private static void warnings(TLObject obj, Map<TLStructuredTypePart, List<ConstraintCheck>> checks,
			List<Point> result) {
		if (obj == null || !obj.tValid()) {
			return;
		}
		for (TLStructuredTypePart part : obj.tType().getAllParts()) {
			if (part.isDerived()) {
				continue;
			}
			if (part.getModelKind() == ModelKind.REFERENCE && ((TLReference) part).isComposite()) {
				Object value = obj.tValue(part);
				if (value instanceof Collection<?> children) {
					for (Object child : children) {
						if (child instanceof TLObject childObject) {
							warnings(childObject, checks, result);
						}
					}
				} else if (value instanceof TLObject child) {
					warnings(child, checks, result);
				}
				continue;
			}
			for (ConstraintCheck check : checks.computeIfAbsent(part, OpenPoints::warningChecks)) {
				ResKey problem = check.check(obj, part);
				if (problem != null) {
					result.add(new Point(Kind.WARNING, obj, part, problem, obj instanceof GroupAddress ? obj : null,
						List.of(), null, List.of()));
				}
			}
		}
	}

	/**
	 * The checks of the given attribute that a form shows as warnings.
	 */
	private static List<ConstraintCheck> warningChecks(TLStructuredTypePart part) {
		TLConstraints constraints = part.getAnnotation(TLConstraints.class);
		if (constraints == null) {
			return List.of();
		}
		List<ConstraintCheck> result = new ArrayList<>();
		for (PolymorphicConfiguration<? extends ConstraintCheck> config : constraints.getConstraints()) {
			ConstraintCheck check = SimpleInstantiationContext.CREATE_ALWAYS_FAIL_IMMEDIATELY.getInstance(config);
			if (check.type() == ConstraintCheck.ConstraintType.WARNING) {
				result.add(check);
			}
		}
		return result;
	}

	private static ResKey cause(RuleReads.Cause cause) {
		switch (cause) {
			case NO_READ_FLAG:
				return I18NConstants.OPEN_POINT_CAUSE_NO_READ_FLAG;
			case SEVERAL_SENDERS:
				return I18NConstants.OPEN_POINT_CAUSE_SEVERAL_SENDERS;
			case READ_FLAG_NOT_SENDING:
				return I18NConstants.OPEN_POINT_CAUSE_READ_FLAG_NOT_SENDING;
			case NOT_SENDING:
				return I18NConstants.OPEN_POINT_CAUSE_NOT_SENDING;
			default:
				return I18NConstants.OPEN_POINT_CAUSE_NO_OBJECT;
		}
	}

	/**
	 * The points of one device together, the devices by their individual addresses, within a device
	 * by the object, then by the datapoint.
	 */
	private static final Comparator<Point> BY_DEVICE = Comparator
		.comparing((Point point) -> deviceKey(point), OpenPoints::compareAddresses)
		.thenComparing(point -> point.connections().isEmpty() ? ""
			: String.valueOf(GroupAddressConnections.objectText(point.connections().get(0))))
		.thenComparing(point -> point.datapoint() == null ? "" : DatapointNames.name(point.datapoint()));

	private static String deviceKey(Point point) {
		if (point.connections().isEmpty()) {
			return "";
		}
		return GroupAddressConnections.addressText(GroupAddressConnections.device(point.connections().get(0)));
	}

	/** Individual addresses <code>1.1.6</code> by their numbers, other texts after them. */
	private static int compareAddresses(String left, String right) {
		String[] a = left.split("\\.");
		String[] b = right.split("\\.");
		for (int n = 0; n < Math.min(a.length, b.length); n++) {
			int result;
			try {
				result = Integer.compare(Integer.parseInt(a[n]), Integer.parseInt(b[n]));
			} catch (NumberFormatException ex) {
				result = a[n].compareTo(b[n]);
			}
			if (result != 0) {
				return result;
			}
		}
		return Integer.compare(a.length, b.length);
	}

	// ---- the rows of the table and the fixes the user chooses ---------------------------------

	/**
	 * The points as rows of a table: dictionaries with the point ({@link #ROW_POINT}), a key unique
	 * among the rows (<code>key</code>), the color role of the row (<code>role</code>), and the values
	 * of the columns in the language of the reader: <code>kind</code>, <code>object</code> (the object the application shows the point's object at,
	 * {@link #anchor(TLObject)}), <code>field</code>, <code>datapoint</code>, <code>device</code>
	 * (the devices of the objects meant), <code>deviceObject</code> (the communication objects meant),
	 * <code>cause</code>, <code>message</code> and <code>fixes</code> (the labels of the fixes, one
	 * line each).
	 */
	public static List<Map<String, Object>> rows(List<Point> points) {
		Resources resources = Resources.getInstance();
		Map<String, Integer> keys = new HashMap<>();
		List<Map<String, Object>> result = new ArrayList<>();
		for (Point point : points) {
			String message = resources.getString(point.message());
			String key = point.kind() + "|" + point.object().tId() + "|"
				+ (point.field() == null ? "" : point.field().getName()) + "|" + message;
			int occurrence = keys.merge(key, Integer.valueOf(1), Integer::sum).intValue();
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("key", occurrence == 1 ? key : key + "#" + occurrence);
			row.put(ROW_POINT, point);
			row.put("kind", resources.getString(point.kind().label()));
			row.put("role", point.kind() == Kind.REFUSAL ? "error" : point.kind() == Kind.WARNING ? "warning" : "info");
			row.put("object", anchor(point.object()));
			row.put("field", point.field() == null ? null : MetaLabelProvider.INSTANCE.getLabel(point.field()));
			row.put("datapoint", point.datapoint());
			List<TLObject> devices = new ArrayList<>();
			List<String> objects = new ArrayList<>();
			for (TLObject connection : point.connections()) {
				TLObject device = GroupAddressConnections.device(connection);
				if (device != null && !devices.contains(device)) {
					devices.add(device);
				}
				String text = GroupAddressConnections.objectText(connection);
				if (text != null && !objects.contains(text)) {
					objects.add(text);
				}
			}
			row.put("device", devices);
			row.put("deviceObject", objects.isEmpty() ? null : String.join(", ", objects));
			row.put("cause", point.cause() == null ? null : resources.getString(point.cause()));
			row.put("message", message);
			List<String> fixes = new ArrayList<>();
			for (Fix fix : point.fixes()) {
				fixes.add(resources.getString(fix.label()));
			}
			row.put("fixes", fixes.isEmpty() ? null : String.join("\n", fixes));
			result.add(Collections.unmodifiableMap(row));
		}
		return result;
	}

	/**
	 * The object the application shows the given object at: the object itself or the nearest object
	 * containing it that has a place in the views (a display target, e.g. the rule of a trigger); the
	 * object itself where none has.
	 */
	public static TLObject anchor(TLObject object) {
		if (!DisplayTargetService.Module.INSTANCE.isActive()) {
			return object;
		}
		DisplayTargetService targets = DisplayTargetService.getInstance();
		for (TLObject node = object; node != null; node = node.tContainer()) {
			if (targets.hasTarget(node.tType())) {
				return node;
			}
		}
		return object;
	}

	/**
	 * The points of the given value: a point, a row of {@link #rows(List)}, or a collection of them
	 * (the selection of a table).
	 */
	public static List<Point> points(Object value) {
		List<Point> result = new ArrayList<>();
		if (value instanceof Collection<?> collection) {
			for (Object element : collection) {
				Point point = point(element);
				if (point != null && !result.contains(point)) {
					result.add(point);
				}
			}
		} else {
			Point point = point(value);
			if (point != null) {
				result.add(point);
			}
		}
		return result;
	}

	private static Point point(Object value) {
		if (value instanceof Point point) {
			return point;
		}
		if (value instanceof Map<?, ?> row && row.get(ROW_POINT) instanceof Point point) {
			return point;
		}
		return null;
	}

	/**
	 * What the user chooses from to fix the given points, as rows of a table: for a single point its
	 * fixes, each by its own label; for several points the kinds of fix they offer, each with the
	 * number of points offering it. A row is a dictionary with a key unique among the rows
	 * (<code>key</code>), the {@link Fix} or {@link FixKind} chosen (<code>choice</code>), its label
	 * (<code>label</code>) and the number of points it applies to (<code>points</code>).
	 */
	public static List<Map<String, Object>> choices(Collection<Point> points) {
		Resources resources = Resources.getInstance();
		List<Map<String, Object>> result = new ArrayList<>();
		if (points.size() == 1) {
			int n = 0;
			for (Fix fix : points.iterator().next().fixes()) {
				result.add(choice("fix" + n++, fix, resources.getString(fix.label()), 1));
			}
			return result;
		}
		Map<String, FixKind> kinds = new LinkedHashMap<>();
		Map<String, Integer> counts = new HashMap<>();
		for (Point point : points) {
			Set<String> seen = new HashSet<>();
			for (Fix fix : point.fixes()) {
				String id = fix.kind().id();
				kinds.putIfAbsent(id, fix.kind());
				if (seen.add(id)) {
					counts.merge(id, Integer.valueOf(1), Integer::sum);
				}
			}
		}
		for (FixKind kind : kinds.values()) {
			result.add(choice(kind.id(), kind, resources.getString(kind.label()), counts.get(kind.id()).intValue()));
		}
		return result;
	}

	private static Map<String, Object> choice(String key, Object choice, String label, int points) {
		Map<String, Object> row = new LinkedHashMap<>();
		row.put("key", key);
		row.put("choice", choice);
		row.put("label", label);
		row.put("points", Integer.valueOf(points));
		return Collections.unmodifiableMap(row);
	}

	/**
	 * Applies the chosen fix to the given points. Must run in a transaction.
	 *
	 * @param points
	 *        The points the user selected.
	 * @param choice
	 *        What the user chose ({@link #choices(Collection)}, or its row): a {@link Fix} of one of
	 *        the points, which is applied alone, or a {@link FixKind}, which applies to each point
	 *        the fix of that kind it offers, where it offers exactly one.
	 * @return What was left alone, for the user: the points without a fix of the kind and those with
	 *         several, from which the user chooses one point by point; <code>null</code> where every
	 *         point got its fix.
	 */
	public static ResKey apply(Collection<Point> points, Object choice) {
		Object chosen = choice instanceof Map<?, ?> row ? row.get("choice") : choice;
		if (chosen instanceof Fix fix) {
			for (Point point : points) {
				if (point.fixes().contains(fix)) {
					fix.apply();
					return null;
				}
			}
			return null;
		}
		if (!(chosen instanceof FixKind kind)) {
			return null;
		}
		List<String> without = new ArrayList<>();
		List<String> several = new ArrayList<>();
		for (Point point : points) {
			List<Fix> fixes = point.fixes(kind);
			if (fixes.size() == 1) {
				fixes.get(0).apply();
			} else if (fixes.isEmpty()) {
				without.add(name(point));
			} else {
				several.add(name(point));
			}
		}
		List<ResKey> parts = new ArrayList<>();
		if (!without.isEmpty()) {
			parts.add(I18NConstants.OPEN_POINTS_WITHOUT_FIX__FIX_POINTS.fill(kind.label(), String.join("; ", without)));
		}
		if (!several.isEmpty()) {
			parts.add(I18NConstants.OPEN_POINTS_SEVERAL_FIXES__FIX_POINTS.fill(kind.label(), String.join("; ", several)));
		}
		if (parts.isEmpty()) {
			return null;
		}
		Resources resources = Resources.getInstance();
		List<String> texts = new ArrayList<>();
		for (ResKey part : parts) {
			texts.add(resources.getString(part));
		}
		return ResKey.text(String.join("\n", texts));
	}

	/**
	 * A point named for the user: its object and, where it has one, its datapoint.
	 */
	private static String name(Point point) {
		String object = MetaLabelProvider.INSTANCE.getLabel(point.object());
		return point.datapoint() == null ? object : object + " – " + DatapointNames.name(point.datapoint());
	}

}
