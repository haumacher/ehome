/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.ehome.programming;

import java.util.List;

import com.top_logic.basic.util.ResKey;
import com.top_logic.layout.provider.MetaLabelProvider;
import com.top_logic.model.TLObject;
import com.top_logic.util.Resources;

import de.haumacher.ehome.knx.FillTextParameter;
import de.haumacher.ehome.model.operational.Button;
import de.haumacher.ehome.model.operational.Channel;
import de.haumacher.ehome.model.operational.Interface;
import de.haumacher.ehome.model.operational.ParameterGroup;
import de.haumacher.ehome.model.operational.ParameterView;
import de.haumacher.ehome.model.operational.Port;
import de.haumacher.ehome.model.operational.Program;
import de.haumacher.ehome.model.operational.Renamable;
import de.haumacher.ehome.model.operational.Separator;
import de.haumacher.ehome.model.operational.TableColumn;
import de.haumacher.ehome.model.operational.TableRow;
import de.haumacher.ehome.model.physical.ChannelInstance;
import de.haumacher.ehome.model.physical.Connector;
import de.haumacher.ehome.model.physical.Device;
import de.haumacher.ehome.model.physical.EhomePhysicalFactory;
import de.haumacher.ehome.modules.InstanceInfo;
import de.haumacher.ehome.modules.ModuleParts;
import de.haumacher.ehome.template.ObjectTypes;

/**
 * The texts a person reads for the parts of a device's configuration (haumacher/ehome #119): the
 * label of a channel, a parameter block, a communication object or a parameter, with the placeholder
 * <code>{{0}}</code> filled with the device's value of the part's text parameter (ETS:
 * <code>TextParameterRefId</code> of a channel, a parameter block or an object reference), and
 * <code>{{0:default}}</code> with its default where the value is empty or the part has no text
 * parameter (see {@link FillTextParameter#fill(String, Object)}). The arguments of a module
 * instance (<code>{{argument}}</code>) are in the part's texts already (it is the part in its
 * instance, see {@link de.haumacher.ehome.modules.ModuleParts}).
 */
public final class DeviceTexts {

	private DeviceTexts() {
		// Static only.
	}

	/**
	 * The label of the given part of the device's configuration (or of the device itself), as the
	 * editor shows it.
	 */
	public static String label(TLObject device, Object part) {
		if (part instanceof Channel channel) {
			String title = renamed(device, channel);
			String label = title != null ? fill(device, numbered(channel, title), channel.getTextParameter())
				: fill(device, channel.getDisplayName(), channel.getTextParameter());
			return withInstance(device, channel, label);
		}
		if (part instanceof ParameterGroup group) {
			String title = renamed(device, group);
			return fill(device, title != null ? title : group.getDisplayName(),
				group.getTextParameter());
		}
		if (part instanceof Interface placed) {
			return fill(device, placed.getDisplayName(), placed.getTextParameter());
		}
		if (part instanceof ParameterView view) {
			return fill(device, view.getTitle(), null);
		}
		if (part instanceof Separator separator) {
			// The text of a separator of the parameter dialog (haumacher/ehome #239), renamed where a rename is in
			// effect; nothing for an empty one.
			String title = renamed(device, separator);
			if (title != null) {
				return title;
			}
			ResKey text = separator.getText();
			return text == null ? "" : Resources.getInstance().getString(text);
		}
		if (part instanceof Button button) {
			// The text on a button of the parameter dialog (haumacher/ehome #158).
			ResKey text = button.getText();
			return text == null ? button.getExtId() : Resources.getInstance().getString(text);
		}
		return MetaLabelProvider.INSTANCE.getLabel(part);
	}

	/**
	 * The label of a communication object in the parameter dialog (haumacher/ehome #240): its {@link #label(TLObject,
	 * Object) text} and its {@link #function(TLObject, Interface) function}, "Kanal A: KZ – Sperren"; the text alone
	 * for an object without a function.
	 */
	public static String objectLabel(TLObject device, Interface placed) {
		String text = label(device, placed);
		String function = function(device, placed);
		if (function == null) {
			return text;
		}
		return Resources.getInstance().getString(I18NConstants.OBJECT_FUNCTION__TEXT_FUNCTION.fill(text, function));
	}

	/**
	 * The function of a communication object in the device (haumacher/ehome #240): the function entered in the
	 * project at the device's connector of the object, else the one of the object's placement in the program (ETS:
	 * <code>ComObjectRef@FunctionText</code>), else the object's own (ETS: <code>ComObject@FunctionText</code>);
	 * <code>null</code> if none of them has one. The order of <code>ehome.physical:Connector#displayName</code>.
	 */
	public static String function(TLObject device, Interface placed) {
		if (ObjectTypes.connector(device, placed) instanceof Connector connector) {
			String entered = connector.getFunction();
			if (entered != null && !entered.isBlank()) {
				return entered.trim();
			}
		}
		String own = localized(placed.getFunction());
		if (own != null) {
			return own;
		}
		Port port = placed.getPort();
		return port == null ? null : localized(port.getFunction());
	}

	private static String localized(ResKey text) {
		if (text == null) {
			return null;
		}
		String result = Resources.getInstance().getString(text, null);
		return result == null || result.isBlank() ? null : result.trim();
	}

	/**
	 * The heading of a block shown within the page containing it (haumacher/ehome #239): the title a rename in effect
	 * gives it, else its own text, with <code>{{0}}</code> filled; <code>null</code> for a block without a text (its
	 * name is no heading, and its title parameter stands among its items).
	 */
	public static String heading(TLObject device, ParameterGroup block) {
		String title = renamed(device, block);
		if (title == null) {
			ResKey text = block.getDescription();
			title = text == null ? null : Resources.getInstance().getString(text);
		}
		if (title == null || title.isBlank()) {
			return null;
		}
		return fill(device, title, block.getTextParameter());
	}

	/**
	 * The header a row or a column of the table of the given page shows in the device (haumacher/ehome #232): its
	 * text, in a module instance with the arguments of the instance filled, and <code>{{0}}</code> of a row with the
	 * device's value of its text parameter; <code>null</code> for a row or column without a text.
	 *
	 * @param page
	 *        The block laid out as the table (a part of a module instance where it is one).
	 */
	public static String header(TLObject device, Object page, Object part) {
		ResKey text;
		ParameterView textParameter = null;
		if (part instanceof TableRow row) {
			text = row.getText();
			textParameter = row.getTextParameter();
		} else if (part instanceof TableColumn column) {
			text = column.getText();
		} else {
			return null;
		}
		if (text == null) {
			return null;
		}
		InstanceInfo instance = ModuleParts.instance(page);
		String result = Resources.getInstance().getString(ModuleParts.substitute(text, instance));
		if (result == null || result.isBlank()) {
			return null;
		}
		if (textParameter != null && instance != null) {
			textParameter = (ParameterView) ModuleParts.wrap(textParameter, instance);
		}
		return fill(device, result, textParameter);
	}

	/**
	 * The title a rename in effect gives the given block, channel or separator in the device (haumacher/ehome
	 * #122, #239), <code>null</code> if none does.
	 */
	private static String renamed(TLObject device, Renamable part) {
		if (device == null || ModuleParts.template(part).getRenames().isEmpty()) {
			return null;
		}
		ResKey title = new DeviceConfiguration(device).getRename(part);
		return title == null ? null : Resources.getInstance().getString(title);
	}

	/**
	 * The title of the channel after its number, in the channel's own notation ("18d: Logikkanäle",
	 * haumacher/ehome #162).
	 */
	private static String numbered(Channel channel, String title) {
		String number = channel.getNumber();
		return number == null || number.isBlank() ? title : number.trim() + ": " + title;
	}

	/**
	 * The label of a channel with what the project says of it in the device (ETS 6: ChannelInstance,
	 * haumacher/ehome #122): "1: Kanal A – Binäreingang Küchentür", with "(inactive)" for a channel the
	 * project deactivated.
	 */
	private static String withInstance(TLObject device, Channel channel, String label) {
		ChannelInstance instance = (ChannelInstance) channelInstance(device, channel);
		if (instance == null) {
			return label;
		}
		String result = label;
		String description = instance.getDescription();
		if (description != null && !description.isBlank()) {
			result = Resources.getInstance().getString(
				I18NConstants.CHANNEL_DESCRIPTION__CHANNEL_DESCRIPTION.fill(label, description.trim()));
		}
		if (Boolean.FALSE.equals(instance.tValue(EhomePhysicalFactory.getActiveChannelInstanceAttr()))) {
			result = Resources.getInstance().getString(I18NConstants.CHANNEL_INACTIVE__CHANNEL.fill(result));
		}
		return result;
	}

	/**
	 * What the project says of the given channel (a channel of the program or of a module instance) in
	 * the device (<code>ehome.physical:ChannelInstance</code>), <code>null</code> if nothing.
	 */
	public static TLObject channelInstance(TLObject device, Channel channel) {
		if (!(device instanceof Device known)) {
			return null;
		}
		List<? extends ChannelInstance> instances = known.getChannelInstances();
		if (instances.isEmpty()) {
			return null;
		}
		String id = ModuleParts.partId(channel);
		Program program = ModuleParts.programOf(channel);
		String programId = program == null ? null : program.getExtId();
		for (ChannelInstance instance : instances) {
			String ref = instance.getChannel();
			if (ref == null) {
				continue;
			}
			String full = ref.trim();
			if (!full.startsWith("M-") && programId != null) {
				// ETS 6 names the channel relative to the program.
				full = programId + "_" + full;
			}
			if (full.equals(id)) {
				return instance;
			}
		}
		return null;
	}

	/**
	 * The given text with <code>{{0}}</code> filled with the device's value of the given text
	 * parameter (none: the placeholder's default, else nothing).
	 */
	public static String fill(TLObject device, String text, ParameterView textParameter) {
		if (text == null || !text.contains("{{")) {
			return text;
		}
		Object value = device == null || textParameter == null ? null : DeviceSettings.effectiveValue(device, textParameter);
		return FillTextParameter.fill(text, value);
	}

}
