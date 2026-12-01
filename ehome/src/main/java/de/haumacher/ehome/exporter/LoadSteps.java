/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.ehome.exporter;

import static de.haumacher.ehome.exporter.Values.bool;
import static de.haumacher.ehome.exporter.Values.classifier;
import static de.haumacher.ehome.exporter.Values.extId;
import static de.haumacher.ehome.exporter.Values.hex;
import static de.haumacher.ehome.exporter.Values.list;
import static de.haumacher.ehome.exporter.Values.number;
import static de.haumacher.ehome.exporter.Values.ref;
import static de.haumacher.ehome.exporter.Values.string;

import java.util.List;
import java.util.Set;

import javax.xml.stream.XMLStreamException;

import com.top_logic.model.TLClassifier;
import com.top_logic.model.TLObject;

import de.haumacher.ehome.model.operational.LoadErrorHandling;
import de.haumacher.ehome.model.operational.LoadStep;
import de.haumacher.ehome.model.operational.LoadStepKind;
import de.haumacher.ehome.model.operational.ProgramMessage;

/**
 * Writes the steps of a load procedure (<code>ehome.operational:LoadStep</code>) of a mask version or
 * an application program, as the import reads them (<code>load-step</code> in
 * <code>etsImporter.xml</code>): the element name is <code>LdCtrl</code> and the kind of the step. A switch
 * among the steps (haumacher/ehome #230) is written as <code>choose</code> with its <code>when</code>
 * holding their steps, as ETS 5 and 6 write it: schema 11 has no counterpart, and leaving it out would
 * give a download of the program read back from the export steps that do not depend on the configuration
 * (doc/knx/export.md). Likewise the handlings of the failures of a step (haumacher/ehome #231) as its
 * <code>OnError</code> children, referring to the program's messages (<code>ProgramExport</code>), and the mask
 * and inversion of a comparison (haumacher/ehome #234) as its attributes <code>Mask</code> and <code>Invert</code>.
 */
final class LoadSteps {

	/**
	 * The kinds of steps with the (required) attribute <code>Verify</code>; the model reads a missing
	 * boolean as <code>false</code>, so the kind decides whether the attribute is written.
	 */
	private static final Set<String> VERIFIED = Set.of("WriteMem", "WriteProp", "WriteRelMem");

	/**
	 * The kinds of steps of newer schemas without a counterpart in schema 11, which the export
	 * leaves out: the master reset of ETS 6.
	 */
	private static final Set<String> SCHEMA_23_ONLY = Set.of("MasterReset");

	private LoadSteps() {
		// Static helpers.
	}

	/**
	 * Writes the steps of the given load procedure as children of the open element.
	 */
	static void write(XmlOut out, TLObject procedure) throws XMLStreamException {
		writeSteps(out, list(procedure, "steps"));
	}

	private static void writeSteps(XmlOut out, List<TLObject> steps) throws XMLStreamException {
		for (TLObject step : steps) {
			String kind = ((LoadStep) step).getKind().getName();
			if (SCHEMA_23_ONLY.contains(kind)) {
				// No such step in schema 11 (doc/knx/export.md).
				continue;
			}
			if (LoadStepKind.SWITCH_CLASSIFIER.equals(kind)) {
				out.open("choose").attr("ParamRefId", extId(ref(step, "input")));
				for (TLObject alternative : list(step, "cases")) {
					out.open("when")
						.attr("test", string(alternative, "pattern"))
						.attr("default", Values.trueOnly(alternative, "isDefault", "true"));
					writeSteps(out, list(alternative, "steps"));
					out.close();
				}
				out.close();
				continue;
			}
			out.open("LdCtrl" + kind)
				.attr("LsmIdx", number(step, "stateMachine"))
				.attr("ObjIdx", number(step, "objectIndex"))
				.attr("ObjType", number(step, "objectType"))
				.attr("Occurrence", number(step, "occurrence"))
				.attr("PropId", number(step, "propertyId"))
				.attr("StartElement", number(step, "startElement"))
				.attr("Count", number(step, "count"))
				.attr("Address", number(step, "address"))
				.attr("Size", number(step, "size"))
				.attr("Offset", number(step, "offset"))
				.attr("InlineData", hex(step, "inlineData"))
				.attr("Mask", hex(step, "compareMask"))
				.attr("Invert", Values.trueOnly(step, "inverted", "true"))
				.attr("Verify", VERIFIED.contains(kind) ? bool(step, "verify") : null)
				.attr("SegType", number(step, "segmentType"))
				.attr("Access", number(step, "segmentAccess"))
				.attr("MemType", number(step, "memoryType"))
				.attr("SegFlags", number(step, "segmentFlags"))
				.attr("Mode", number(step, "mode"))
				.attr("Fill", number(step, "fill"))
				.attr("InitPtr", number(step, "initPointer"))
				.attr("SavePtr", number(step, "savePointer"))
				.attr("SerialPtr", number(step, "serialPointer"))
				.attr("Callback", number(step, "callback"))
				.attr("Seg0", number(step, "segment0"))
				.attr("Seg1", number(step, "segment1"))
				.attr("MilliSeconds", number(step, "milliseconds"))
				.attr("Name", classifier(step, "controlVariable"))
				.attr("Value", kind.equals("SetControlVariable") ? bool(step, "controlValue") : null)
				.attr("LdCtrlFilter", number(step, "errorFilter"))
				.attr("OriginalError", number(step, "originalError"))
				.attr("MappedError", number(step, "mappedError"))
				.attr("TextId", number(step, "textId"))
				.attr("PropType", string(step, "propertyType"))
				.attr("MaxElements", number(step, "maxElements"))
				.attr("ReadAccess", number(step, "readLevel"))
				.attr("WriteAccess", number(step, "writeLevel"))
				.attr("Writable", kind.equals("DeclarePropDesc") ? bool(step, "writable") : null)
				.attr("UseFunctionProp", Values.trueOnly(step, "useFunctionProperty", "true"))
				.attr("MergeId", number(step, "mergeId"))
				.attr("AppliesTo", classifier(step, "appliesTo"))
				.attr("AddressSpace", classifier(step, "addressSpace"));
			writeErrorHandlings(out, (LoadStep) step);
			out.close();
		}
	}

	/**
	 * Writes the handlings of the failures of the given step (haumacher/ehome #231) as ETS 5 and 6 write them:
	 * an <code>OnError</code> per cause with the message of the program.
	 */
	private static void writeErrorHandlings(XmlOut out, LoadStep step) throws XMLStreamException {
		for (LoadErrorHandling handling : step.getErrorHandlings()) {
			TLClassifier cause = handling.getCause();
			ProgramMessage message = handling.getMessage();
			out.open("OnError")
				.attr("Cause", cause == null ? null : cause.getName())
				.attr("MessageRef", message == null ? null : message.getExtId())
				.close();
		}
	}

}
