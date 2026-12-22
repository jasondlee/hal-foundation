/*
 *  Copyright 2026 Red Hat
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */
package org.jboss.hal.op.observability;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.jboss.hal.dmr.ModelNode;
import org.jboss.hal.dmr.Property;
import org.patternfly.component.modal.Modal;

import elemental2.core.JsDate;
import elemental2.dom.Element;
import elemental2.dom.HTMLElement;
import jsinterop.base.Js;

import static org.jboss.elemento.Elements.div;
import static org.jboss.hal.op.observability.ObservabilityMessages.observabilityMsg;
import static org.jboss.hal.op.observability.ObservabilityPage.element;
import static org.jboss.hal.op.observability.ObservabilityPage.optionalText;
import static org.patternfly.component.modal.Modal.modal;
import static org.patternfly.component.modal.ModalBody.modalBody;
import static org.patternfly.component.modal.ModalHeader.modalHeader;
import static org.patternfly.component.tabs.Tab.tab;
import static org.patternfly.component.tabs.TabContent.tabContent;
import static org.patternfly.component.tabs.Tabs.tabs;
import static org.patternfly.style.Size.lg;

/** Builds the focused trace and metric views in the console's native dialogs. */
final class ObservabilityDetails {

    private static final String CHART_COLOR = "--pf-t--global--color--brand--default";
    private static final String TIMESTAMP = "timestamp";
    private static final String DURATION = "duration";

    /** Identifies a series by source, instrument, aggregation, statistic, unit and labels. */
    record MetricSeries(String name, String source, String type, String temporality, String statistic, String unit,
            ModelNode attributes) {

        /** Returns the labels as compact plain text for the series card. */
        String labelText() {
            return attributes == null ? "" : attributes.asPropertyList().stream()
                    .map(property -> property.getName() + ": " + property.getValue().asString())
                    .collect(Collectors.joining(" · "));
        }
    }

    /** Creates a trace dialog with its timing lanes and readable details for each span. */
    static Modal trace(String id, List<ModelNode> spans) {
        ModelNode first = spans.get(0);
        HTMLElement body = div().style("display", "grid").style("gap", "0.75rem").element();
        HTMLElement traceFields = fieldList();
        addField(traceFields, observabilityMsg().traceId(), id);
        body.appendChild(traceFields);
        body.appendChild(element("h3", observabilityMsg().waterfall()));
        long start = first.get(TIMESTAMP).asLong();
        double elapsed = traceDuration(spans);
        for (ModelNode span : spans) {
            long offset = span.get(TIMESTAMP).asLong() - start;
            double duration = span.get(DURATION).asDouble();
            String status = optionalText(span, "status");
            HTMLElement details = element("details", "");
            details.appendChild(element("summary", span.get("name").asString()
                    + " · " + observabilityMsg().spanTime(Long.toString(offset), number(duration))));
            if (span == first) {
                details.setAttribute("open", "");
            }
            HTMLElement fields = fieldList();
            addField(fields, observabilityMsg().spanId(), span.get("span-id").asString());
            String parent = optionalText(span, "parent-span-id");
            if (!parent.isEmpty()) {
                addField(fields, observabilityMsg().parentSpan(), parent);
            }
            if (!status.isEmpty()) {
                addField(fields, observabilityMsg().status(), status);
            }
            addField(fields, observabilityMsg().started(), date(span.get(TIMESTAMP).asLong()));
            addField(fields, observabilityMsg().duration(), number(duration) + " ms");
            details.appendChild(fields);
            if (span.hasDefined("attributes") && !span.get("attributes").asPropertyList().isEmpty()) {
                details.appendChild(element("h4", observabilityMsg().spanAttributes()));
                details.appendChild(attributes(span.get("attributes")));
            }
            body.appendChild(details);
            body.appendChild(div().style("height", "0.5rem")
                    .style("background", "var(--pf-t--global--background--color--secondary--default)")
                    .add(div().style("margin-left", percent(offset, elapsed)).style("width", percent(duration, elapsed))
                            .style("min-width", "2px").style("height", "100%").style("background", "var(" + CHART_COLOR + ")"))
                    .element());
        }
        return detailDialog(first.get("name").asString()).addBody(modalBody().add(body));
    }

    /** Computes the total observed interval across all spans in a trace ordered by start time. */
    static double traceDuration(List<ModelNode> spans) {
        long start = spans.get(0).get(TIMESTAMP).asLong();
        return spans.stream().mapToDouble(span -> span.get(TIMESTAMP).asLong() - start
                + span.get(DURATION).asDouble()).max().orElse(0);
    }

    /** Associates a captured reading with its series for the chronological data table. */
    private record MetricReading(MetricSeries series, ModelNode sample) {}

    /** Shows the expanded chart alongside raw recordings from all of the meter's tag sets. */
    static Modal metric(MetricSeries series, Map<MetricSeries, List<ModelNode>> samples, HTMLElement chart) {
        String valueHeading = "COUNTER".equals(series.type())
                ? "DELTA".equals(series.temporality()) ? observabilityMsg().intervalTotal() : observabilityMsg().cumulativeTotal()
                : observabilityMsg().value();
        HTMLElement values = table(observabilityMsg().time(), observabilityMsg().statistic(), valueHeading, observabilityMsg().labels());
        HTMLElement rows = element("tbody", "");
        values.appendChild(rows);
        List<MetricReading> readings = new ArrayList<>();
        samples.forEach((key, points) -> points.forEach(point -> readings.add(new MetricReading(key, point))));
        readings.sort(Comparator.comparingLong((MetricReading reading) -> reading.sample().get(TIMESTAMP).asLong()).reversed());
        for (MetricReading reading : readings) {
            ModelNode sample = reading.sample();
            HTMLElement row = element("tr", "");
            row.appendChild(element("td", date(sample.get(TIMESTAMP).asLong())));
            row.appendChild(element("td", reading.series().statistic()));
            row.appendChild(element("td", metricValue(sample.get("value").asDouble(), reading.series().unit())));
            row.appendChild(element("td", reading.series().labelText()));
            rows.appendChild(row);
        }
        HTMLElement context = fieldList();
        addField(context, observabilityMsg().metricSource(), series.source());
        var views = tabs()
                .addItem(tab("chart", observabilityMsg().chart()).addContent(tabContent().add(div().style("padding-top", "1rem").add(chart))))
                .addItem(tab("data", observabilityMsg().data()).addContent(tabContent().add(values)));
        Modal dialog = detailDialog(series.name()).width("75vw").maxWidth("75vw").style("height", "75vh")
                .addBody(modalBody().add(context).add(views));
        Element backdrop = dialog.element().closest(".pf-v6-c-backdrop");
        if (backdrop != null) {
            backdrop.addEventListener("click", event -> {
                if (!dialog.element().contains(Js.cast(event.target))) {
                    dialog.close(event, true);
                }
            });
        }
        return dialog;
    }

    /** Gives each detail dialog a visible title and a matching accessible name. */
    private static Modal detailDialog(String title) {
        Modal dialog = modal().size(lg).addHeader(modalHeader().addTitle(title));
        dialog.element().removeAttribute("aria-labelledby");
        dialog.element().setAttribute("aria-label", title);
        return dialog;
    }

    /** Creates a compact PatternFly table whose headings describe the columns. */
    static HTMLElement table(String... columns) {
        HTMLElement table = element("table", "");
        table.className = "pf-v6-c-table pf-m-compact";
        HTMLElement header = element("thead", "");
        HTMLElement row = element("tr", "");
        for (String column : columns) {
            HTMLElement heading = element("th", column);
            heading.setAttribute("scope", "col");
            row.appendChild(heading);
        }
        header.appendChild(row);
        table.appendChild(header);
        return table;
    }

    /** Presents telemetry attributes as name/value pairs with text-only insertion. */
    private static HTMLElement attributes(ModelNode attributes) {
        HTMLElement fields = fieldList();
        for (Property attribute : attributes.asPropertyList()) {
            addField(fields, attribute.getName(), attribute.getValue().asString());
        }
        return fields;
    }

    /** Creates an accessible definition list for identifying fields. */
    private static HTMLElement fieldList() {
        HTMLElement fields = element("dl", "");
        fields.style.setProperty("display", "grid");
        fields.style.setProperty("grid-template-columns", "minmax(0, 1fr) minmax(0, 2fr)");
        fields.style.setProperty("gap", "0.25rem 1rem");
        fields.style.setProperty("overflow-wrap", "anywhere");
        return fields;
    }

    /** Adds one field while keeping untrusted telemetry as text. */
    private static void addField(HTMLElement fields, String name, String value) {
        fields.appendChild(element("dt", name));
        fields.appendChild(element("dd", value));
    }

    /** Formats a capture timestamp in the operator's local time zone. */
    static String date(long timestamp) {
        return new JsDate((double) timestamp).toLocaleString();
    }

    /** Formats a numeric value together with its display unit. */
    static String metricValue(double value, String unit) {
        String label = displayUnit(unit);
        return number(value) + (label.isEmpty() ? "" : " " + label);
    }

    /** Removes brace-delimited annotations while preserving the measured unit. */
    static String displayUnit(String unit) {
        if (unit.indexOf('{') < 0) {
            return unit;
        }
        String label = unit.replaceAll("\\{[^{}]*\\}", "").trim();
        return label.startsWith("/") ? "1" + label : label;
    }

    /** Formats telemetry without rounding very small, nonzero readings away. */
    static String number(double value) {
        double magnitude = Math.abs(value);
        if (value == 0) {
            return "0";
        }
        if (magnitude >= 0.001 && magnitude < 1e12) {
            double rounded = Math.rint(value * 1000) / 1000;
            return rounded == (long) rounded ? Long.toString((long) rounded) : Double.toString(rounded);
        }
        return Double.toString(value);
    }

    /** Maps a waterfall offset or duration onto the trace's time scale. */
    private static String percent(double value, double extent) {
        return (extent > 0 ? Math.max(0, 100 * value / extent) : 0) + "%";
    }
}
