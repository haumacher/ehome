/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.ehome.programming.download;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import com.top_logic.basic.config.ConfigurationException;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.xml.TagUtil;
import com.top_logic.knowledge.service.Revision;
import com.top_logic.knowledge.wrap.WrapperHistoryUtils;
import com.top_logic.model.TLClassifier;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLType;
import com.top_logic.model.search.expr.EvalContext;
import com.top_logic.model.search.expr.GenericMethod;
import com.top_logic.model.search.expr.SearchExpression;
import com.top_logic.model.search.expr.config.dom.Expr;
import com.top_logic.model.search.expr.config.operations.AbstractSimpleMethodBuilder;
import com.top_logic.util.Resources;

import de.haumacher.ehome.connection.BusSessionLink;
import de.haumacher.ehome.model.operational.Program;
import de.haumacher.ehome.model.physical.Device;
import de.haumacher.ehome.modules.ModuleInstances;
import de.haumacher.ehome.programming.DeviceChanges;
import de.haumacher.ehome.programming.DeviceConfiguration;
import de.haumacher.ehome.programming.DownloadImage;
import de.haumacher.ehome.programming.DownloadImage.Block;
import de.haumacher.ehome.view.JobInputs;

/**
 * The TL-Script functions of the programming tab of a device: the plan of its download for the
 * preview, the reasons a command is refused, and the confirmation texts.
 *
 * <p>
 * Each function takes the device (<code>ehome.physical:Device</code>); those of the download take
 * in addition whether it writes the parameters only (a Boolean, {@link DownloadPlan.Kind#PARAMETERS},
 * else {@link DownloadPlan.Kind#FULL}; haumacher/ehome #195). Each is registered in
 * <code>ehomeConf.config.xml</code> under the name of its {@link Function} constant with the
 * {@link Builder} of this class. The plan depends on the device's settings and connections, so a
 * view calling them names those types in <code>observed-types</code>.
 * </p>
 */
public class ProgrammingFunctions extends GenericMethod {

	/**
	 * The functions, named as they are registered.
	 */
	public enum Function {
		/**
		 * <code>downloadPlanRows(device, parametersOnly?)</code>: the operations of the download, as rows.
		 */
		downloadPlanRows,
		/**
		 * <code>downloadSummary(device, parametersOnly?)</code>: the number of operations and bytes, and
		 * the procedure.
		 */
		downloadSummary,
		/** <code>downloadProblems(device, parametersOnly?)</code>: why the download is refused (texts). */
		downloadProblems,
		/** <code>downloadImageDump(device)</code>: the download image as HTML (a preformatted text). */
		downloadImageDump,
		/**
		 * <code>downloadVeto(device, parametersOnly?)</code>: why the download command, which enqueues
		 * the download in the project's {@link DownloadQueue}, is disabled, or nothing; also while the
		 * device waits in the queue for a download covering this one (haumacher/ehome #218).
		 */
		downloadVeto,
		/** <code>addressVeto(device)</code>: why the address command is disabled, or nothing. */
		addressVeto,
		/** <code>compareVeto(device)</code>: why the compare command is disabled, or nothing. */
		compareVeto,
		/** <code>downloadConfirmation(device, parametersOnly?)</code>: the question before a download. */
		downloadConfirmation,
		/**
		 * <code>downloadParametersOnly(device)</code>: whether the download offers the parameters only
		 * at first ({@link ProgrammingFunctions#parametersOnlyByDefault(TLObject)}).
		 */
		downloadParametersOnly,
		/** <code>addressConfirmation(device)</code>: the question before writing the address. */
		addressConfirmation,
		/**
		 * <code>layoutVeto(device)</code>: why the full download replacing the layout of the device's
		 * modules is disabled, or nothing (haumacher/ehome #119).
		 */
		layoutVeto,
		/**
		 * <code>layoutConfirmation(device)</code>: the question before the full download replacing the
		 * layout of the device's modules, naming the recorded difference.
		 */
		layoutConfirmation,
		/**
		 * <code>busPath(device or project)</code>: the path to the bus of the project, for a person
		 * ({@link BusPath#describe(TLObject)}): <code>Gateway 192.168.178.81:3671</code> or
		 * <code>Controller homecontrol-f883ec</code>; <code>null</code> if the project has none
		 * (haumacher/ehome #148).
		 */
		busPath,
		/**
		 * <code>controllerBusState(controller)</code>: whether devices can be programmed through the
		 * controller now, as text: "possible", or the reason it is not
		 * ({@link BusSessionLink#veto(TLObject)}).
		 */
		controllerBusState;
	}

	private final Function _function;

	/**
	 * Creates a {@link ProgrammingFunctions}.
	 */
	protected ProgrammingFunctions(String name, Function function, SearchExpression[] arguments) {
		super(name, arguments);
		_function = function;
	}

	@Override
	public GenericMethod copy(SearchExpression[] arguments) {
		return new ProgrammingFunctions(getName(), _function, arguments);
	}

	@Override
	public Object getId() {
		return _function;
	}

	@Override
	public TLType getType(List<TLType> argumentTypes) {
		return null;
	}

	@Override
	public boolean canEvaluateAtCompileTime(Object[] arguments) {
		return false;
	}

	@Override
	protected Object eval(Object[] arguments, EvalContext definitions) {
		if (!(arguments[0] instanceof TLObject device)) {
			return null;
		}
		DownloadPlan.Kind kind = arguments.length > 1 && Boolean.TRUE.equals(arguments[1]) ? DownloadPlan.Kind.PARAMETERS
			: DownloadPlan.Kind.FULL;
		switch (_function) {
			case downloadPlanRows:
				return rows(DownloadPlanner.plan(device, kind));
			case downloadSummary: {
				DownloadPlan plan = DownloadPlanner.plan(device, kind);
				return plan.isExecutable() ? I18NConstants.PLAN_SUMMARY__COUNT_BYTES_PROCEDURE.fill(
					plan.getOperations().size(), plan.bytesWritten(), plan.getProcedure()) : null;
			}
			case downloadProblems: {
				List<String> result = new ArrayList<>();
				for (ResKey problem : DownloadPlanner.plan(device, kind).getProblems()) {
					result.add(Resources.getInstance().getString(problem));
				}
				return result;
			}
			case downloadImageDump: {
				DownloadPlan plan = DownloadPlanner.plan(device, DownloadPlan.Kind.FULL);
				return plan.getImage() == null ? null
					: "<pre>" + TagUtil.encodeXML(plan.getImage().dump(Resources.getInstance())) + "</pre>";
			}
			case downloadVeto:
				return waitingOr(device, kind, () -> enqueueVeto(device, kind));
			case addressVeto:
				return lockedOr(device, () -> downloadVeto(device, DownloadPlan.Kind.ADDRESS));
			case compareVeto:
				return compareVeto(device);
			case downloadConfirmation:
				return (kind == DownloadPlan.Kind.PARAMETERS ? I18NConstants.CONFIRM_PARAMETERS__DEVICE_ADDRESS_PATH_CHANGES
					: I18NConstants.CONFIRM_DOWNLOAD__DEVICE_ADDRESS_PATH_CHANGES).fill(((Device) device).getName(),
						address(device), BusPath.describe(device), changes(device));
			case downloadParametersOnly:
				return Boolean.valueOf(parametersOnlyByDefault(device));
			case addressConfirmation:
				return I18NConstants.CONFIRM_ADDRESS__ADDRESS_PATH.fill(address(device), BusPath.describe(device));
			case layoutVeto:
				return lockedOr(device, () -> downloadVeto(device, DownloadPlan.Kind.LAYOUT));
			case layoutConfirmation:
				return I18NConstants.CONFIRM_LAYOUT__DEVICE_ADDRESS_GATEWAY_DIFFERENCES.fill(((Device) device).getName(),
					address(device), BusPath.describe(device), ModuleInstances.differenceText(device));
			case busPath:
				return BusPath.describe(device);
			case controllerBusState: {
				ResKey veto = BusSessionLink.veto(device);
				return Resources.getInstance().getString(veto == null ? de.haumacher.ehome.connection.I18NConstants.BUS_AVAILABLE : veto);
			}
		}
		return null;
	}

	/**
	 * The device a job of the tab "Programming" is started with: the input <code>device</code> of its
	 * <code>&lt;start-job&gt;</code>, its only input ({@link JobInputs}). Among the arguments of the
	 * command before it stand other objects: the project (device info) and <code>jobDevice</code>,
	 * the device of the job run before, possibly another device.
	 */
	public static TLObject device(List<Object> arguments) {
		if (JobInputs.of(arguments, 1).get(0) instanceof TLObject device) {
			return device;
		}
		throw new IllegalArgumentException("No device as the input of the job among " + arguments);
	}

	/**
	 * Whether a download into the device writes the parameters only unless the user decides otherwise
	 * (haumacher/ehome #195): the device holds the program (<code>Device#loaded</code> includes
	 * <code>ApplicationProgram</code>), and the device's program is the one of the download recorded
	 * last (the revision {@link DeviceChanges#referenceRevision(TLObject)}), and the program allows a
	 * download of the parameters only. Whether the real device
	 * holds the program is checked by the download itself before it writes.
	 */
	public static boolean parametersOnlyByDefault(TLObject device) {
		if (!(((Device) device).getLoaded() instanceof Collection<?> loaded)
			|| loaded.stream().noneMatch(part -> part instanceof TLClassifier c && "ApplicationProgram".equals(c.getName()))) {
			return false;
		}
		Program program = DeviceConfiguration.program(device);
		Revision revision = DeviceChanges.referenceRevision(device);
		if (program == null || program.getNoPartialDownload() || revision == null) {
			return false;
		}
		TLObject recorded = WrapperHistoryUtils.getWrapper(revision, device);
		Program loadedProgram = recorded == null ? null : DeviceConfiguration.program(recorded);
		return loadedProgram != null
			&& Arrays.equals(DownloadPlanner.applicationId(loadedProgram), DownloadPlanner.applicationId(program));
	}

	/**
	 * What the download changes in the device, for a person: the number of changes since its last
	 * download.
	 */
	private static ResKey changes(TLObject device) {
		DeviceChanges changes = DeviceChanges.sinceDownload(device);
		if (changes == null) {
			return I18NConstants.CHANGES_NO_DOWNLOAD;
		}
		return I18NConstants.CHANGES_SINCE_DOWNLOAD__COUNT.fill(changes.getCount());
	}

	private static String address(TLObject device) {
		Integer address = DownloadImage.individualAddress(device);
		return address == null ? "?" : DownloadPlanner.formatAddress(address);
	}

	/**
	 * Why a download of the given kind into the device is refused, <code>null</code> if it can be
	 * started.
	 */
	public static ResKey downloadVeto(TLObject device, DownloadPlan.Kind kind) {
		return downloadVeto(device, kind, true);
	}

	/**
	 * Why the download of the given kind into the device cannot be enqueued, <code>null</code> if it
	 * can: as {@link #downloadVeto(TLObject, DownloadPlan.Kind)}, but a bus session open through the
	 * project's controller (the queue's own download, haumacher/ehome #245) does not refuse: the queue
	 * waits for it.
	 */
	public static ResKey enqueueVeto(TLObject device, DownloadPlan.Kind kind) {
		return downloadVeto(device, kind, false);
	}

	private static ResKey downloadVeto(TLObject device, DownloadPlan.Kind kind, boolean busy) {
		if (!CalimeroWriter.writeEnabled()) {
			return I18NConstants.ERROR_WRITE_DISABLED;
		}
		ResKey gateway = busy ? BusPath.veto(device) : BusPath.availabilityVeto(device);
		if (gateway != null) {
			return gateway;
		}
		DownloadPlan plan = DownloadPlanner.plan(device, kind);
		if (!plan.isExecutable()) {
			List<String> problems = new ArrayList<>();
			for (ResKey problem : plan.getProblems()) {
				problems.add(Resources.getInstance().getString(problem));
			}
			return I18NConstants.ERROR_REFUSED__PROBLEMS.fill(String.join(" ", problems));
		}
		return null;
	}

	/**
	 * Why the download of the given kind into the device is not enqueued: the device waits in the
	 * project's {@link DownloadQueue} for a download covering it ({@link DownloadQueue#waitingVeto(TLObject, boolean)}),
	 * else the given veto.
	 */
	private static ResKey waitingOr(TLObject device, DownloadPlan.Kind kind, Supplier<ResKey> veto) {
		DownloadQueue queue = DownloadQueue.find(device);
		ResKey waiting = queue == null ? null : queue.waitingVeto(device, kind == DownloadPlan.Kind.PARAMETERS);
		return waiting != null ? waiting : veto.get();
	}

	/**
	 * What holds the {@link DownloadLock} of the device's project (another download of the project
	 * runs, haumacher/ehome #200), else the given veto.
	 */
	private static ResKey lockedOr(TLObject device, Supplier<ResKey> veto) {
		ResKey locked = DownloadLock.veto(device);
		return locked != null ? locked : veto.get();
	}

	/**
	 * Why a comparison of the device with its image is refused, <code>null</code> if it can be
	 * started.
	 */
	public static ResKey compareVeto(TLObject device) {
		ResKey gateway = gatewayVeto(device);
		if (gateway != null) {
			return gateway;
		}
		if (DownloadImage.individualAddress(device) == null) {
			return I18NConstants.ERROR_NO_ADDRESS;
		}
		DownloadPlan plan = DownloadPlanner.plan(device, DownloadPlan.Kind.FULL);
		if (plan.getImage() == null) {
			return plan.getProblems().isEmpty() ? I18NConstants.ERROR_NO_PROGRAM : plan.getProblems().get(0);
		}
		if (!plan.getImage().getProblems().isEmpty()) {
			List<ResKey> problems = plan.getImage().getProblems();
			ResKey all = problems.get(0);
			for (int n = 1; n < problems.size(); n++) {
				all = de.haumacher.ehome.programming.I18NConstants.JOIN_SENTENCES__FIRST_NEXT.fill(all, problems.get(n));
			}
			return I18NConstants.ERROR_IMAGE__PROBLEM.fill(all);
		}
		return null;
	}

	/**
	 * Why the path to the bus of the project of the device cannot be used now ({@link BusPath#veto(TLObject)}).
	 */
	private static ResKey gatewayVeto(TLObject device) {
		return BusPath.veto(device);
	}

	/**
	 * The operations of the plan and the blocks it does not load, as rows of the plan's table.
	 */
	static List<Map<String, Object>> rows(DownloadPlan plan) {
		List<Map<String, Object>> result = new ArrayList<>();
		int number = 1;
		for (Operation operation : plan.getOperations()) {
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("number", SearchExpression.toNumber(number++));
			row.put("step", operation.step());
			row.put("operation", Resources.getInstance().getString(operation.description()));
			row.put("bytes", SearchExpression.toNumber(operation.bytesWritten()));
			result.add(row);
		}
		for (Block block : plan.getUnloadedBlocks()) {
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("number", null);
			row.put("step", "");
			row.put("operation", Resources.getInstance().getString(I18NConstants.NOTE_NOT_LOADED__BLOCK.fill(
				CompareJob.blockRange(block.label(), block.address(), block.end()))));
			row.put("bytes", SearchExpression.toNumber(0));
			result.add(row);
		}
		return result;
	}

	/**
	 * Builder of a {@link ProgrammingFunctions} function: the {@link Function} named as the function
	 * is registered.
	 */
	public static final class Builder extends AbstractSimpleMethodBuilder<ProgrammingFunctions> {

		private final Function _function;

		/**
		 * Creates a {@link Builder}.
		 */
		public Builder(InstantiationContext context, Config<?> config) {
			super(context, config);
			_function = Function.valueOf(config.getName());
		}

		@Override
		public ProgrammingFunctions build(Expr expr, SearchExpression[] args) throws ConfigurationException {
			checkArgs(expr, args, 1, 2);
			return new ProgrammingFunctions(getConfig().getName(), _function, args);
		}

		@Override
		public Object getId() {
			return _function;
		}
	}

}
