/*
 *  Copyright 2026 Red Hat
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import jakarta.enterprise.context.Dependent;
import jakarta.inject.Inject;

import org.jboss.elemento.router.LoadedData;
import org.jboss.elemento.router.Page;
import org.jboss.elemento.router.Parameter;
import org.jboss.elemento.router.Place;
import org.jboss.elemento.router.Route;
import org.jboss.hal.dmr.ModelNode;
import org.jboss.hal.dmr.Operation;
import org.jboss.hal.dmr.ResourceAddress;
import org.jboss.hal.dmr.dispatch.Dispatcher;
import org.jboss.hal.env.Environment;
import org.jboss.hal.meta.AddressTemplate;
import org.jboss.hal.op.observability.ObservabilityDetails.MetricSeries;
import org.patternfly.component.modal.Modal;

import elemental2.dom.HTMLElement;
import elemental2.dom.HTMLInputElement;
import elemental2.dom.HTMLOptionElement;
import elemental2.dom.HTMLSelectElement;
import elemental2.dom.KeyboardEvent;
import jsinterop.base.Js;

import static elemental2.dom.DomGlobal.clearInterval;
import static elemental2.dom.DomGlobal.document;
import static elemental2.dom.DomGlobal.setInterval;
import static org.jboss.elemento.Elements.div;
import static org.jboss.elemento.Elements.removeChildrenFrom;
import static org.jboss.hal.dmr.ModelDescriptionConstants.CHILD_TYPE;
import static org.jboss.hal.dmr.ModelDescriptionConstants.READ_CHILDREN_NAMES_OPERATION;
import static org.jboss.hal.op.observability.ObservabilityDetails.date;
import static org.jboss.hal.op.observability.ObservabilityDetails.number;
import static org.jboss.hal.op.observability.ObservabilityMessages.observabilityMsg;
import static org.patternfly.component.button.Button.button;
import static org.patternfly.component.card.Card.card;
import static org.patternfly.component.card.CardBody.cardBody;
import static org.patternfly.component.card.CardTitle.cardTitle;
import static org.patternfly.component.content.Content.content;
import static org.patternfly.component.page.PageSection.pageSection;
import static org.patternfly.component.title.Title.title;
import static org.patternfly.style.Size._3xl;

/** Presents recent WildFly telemetry through the existing authenticated management connection. */
@Dependent
@Route(ObservabilityPage.PATH)
public class ObservabilityPage implements Page {

    /** Route registered for the native halOP navigation item. */
    public static final String PATH = "/observability";

    private static final String METRICS = "metrics";
    private static final String TRACES = "traces";
    private static final String NAME = "name";
    private static final String SOURCE = "source";
    private static final String TIMESTAMP = "timestamp";
    private static final String TRACE_ID = "trace-id";
    private static final String ATTRIBUTES = "attributes";
    private static final int MAX_CARDS = 24;
    private static final int MAX_SAMPLES = 500;
    private static final int INTERVAL_MS = 5000;

    private final Dispatcher dispatcher;
    private final Environment environment;
    private final HTMLSelectElement scope = Js.cast(document.createElement("select"));
    private final HTMLSelectElement metricSource = Js.cast(document.createElement("select"));
    private final HTMLInputElement live = Js.cast(document.createElement("input"));
    private final HTMLInputElement metricFilter = Js.cast(document.createElement("input"));
    private final HTMLElement scopeStatus = div().attr("role", "status").element();
    private final HTMLElement metricStatus = div().attr("role", "status").element();
    private final HTMLElement traceStatus = div().attr("role", "status").element();
    private final HTMLElement metricBody = div().element();
    private final HTMLElement traceList = div().element();
    private Modal details;

    private List<ModelNode> metrics;
    private List<ModelNode> traceSamples;
    private int deploymentRequest;
    private int request;
    private int pending;
    private boolean active;
    private double timer;

    /** Constructs a page tied to the currently selected WildFly management endpoint. */
    @Inject
    public ObservabilityPage(Dispatcher dispatcher, Environment environment) {
        this.dispatcher = dispatcher;
        this.environment = environment;
    }

    /** Renders the local capture controls, chart grid, and trace explorer. */
    @Override
    public Iterable<HTMLElement> elements(Place place, Parameter parameter, LoadedData data) {
        HTMLElement header = pageSection().limitWidth()
                .add(content().add(title(1, _3xl, observabilityMsg().observability()))).element();
        if (!environment.standalone()) {
            return List.of(header, pageSection().add(div().text(observabilityMsg().standaloneOnly())).element());
        }

        scope.appendChild(option("", observabilityMsg().server()));
        metricSource.appendChild(option("", observabilityMsg().allSources()));
        metricSource.appendChild(option("opentelemetry", "OpenTelemetry"));
        metricSource.appendChild(option("micrometer", "Micrometer"));
        scope.addEventListener("change", event -> changeScope());
        metricSource.addEventListener("change", event -> {
            closeDetails();
            metrics = null;
            removeChildrenFrom(metricBody);
            refresh();
        });
        metricFilter.type = "search";
        metricFilter.addEventListener("input", event -> renderMetrics());
        live.type = "checkbox";
        live.checked = true;

        HTMLElement controls = div().style("display", "flex").style("flex-wrap", "wrap")
                .style("align-items", "end").style("gap", "var(--pf-t--global--spacer--md)")
                .add(field(observabilityMsg().scope(), scope))
                .add(field(observabilityMsg().liveRefresh(), live))
                .add(button(observabilityMsg().refresh()).secondary().onClick((event, component) -> {
                    loadDeployments();
                    refresh();
                })).element();
        HTMLElement metricControls = div().style("display", "flex").style("flex-wrap", "wrap")
                .style("gap", "var(--pf-t--global--spacer--md)").style("margin-bottom", "1rem")
                .add(field(observabilityMsg().metricSource(), metricSource))
                .add(field(observabilityMsg().filterMetrics(), metricFilter)).element();

        return List.of(header, pageSection().limitWidth().ouiaId("page-observability")
                .add(div().style("display", "grid").style("gap", "var(--pf-t--global--spacer--lg)")
                        .add(div().add(controls).add(scopeStatus))
                        .add(card().addTitle(cardTitle().text(observabilityMsg().traces()))
                                .addBody(cardBody().add(traceStatus).add(traceList)))
                        .add(card().addTitle(cardTitle().text(observabilityMsg().metrics()))
                                .addBody(cardBody().add(metricControls).add(metricStatus).add(metricBody))))
                .element());
    }

    /** Reads the initial snapshot and starts refreshing while the route is active. */
    @Override
    public void attach() {
        if (environment.standalone()) {
            active = true;
            loadDeployments();
            refresh();
            timer = setInterval(ignored -> {
                if (live.checked && pending == 0 && details == null) {
                    refresh();
                }
            }, INTERVAL_MS);
        }
    }

    /** Stops refreshing and invalidates in-flight replies upon navigation. */
    @Override
    public void detach() {
        active = false;
        request++;
        clearInterval(timer);
        closeDetails();
    }

    /** Reads deployment names through WildFly's access-controlled management model. */
    private void loadDeployments() {
        int token = ++deploymentRequest;
        Operation operation = new Operation.Builder(ResourceAddress.root(), READ_CHILDREN_NAMES_OPERATION)
                .param(CHILD_TYPE, "deployment").build();
        dispatcher.execute(operation, false).then(result -> {
            if (active && token == deploymentRequest) {
                String previous = scope.value;
                removeChildrenFrom(scope);
                scope.appendChild(option("", observabilityMsg().server()));
                result.asList().stream().map(ModelNode::asString).sorted()
                        .forEach(name -> scope.appendChild(option(name, name)));
                scope.value = previous;
                if (scope.selectedIndex < 0) {
                    scope.value = "";
                    changeScope();
                }
                scopeStatus.textContent = "";
            }
            return null;
        }).catch_(error -> {
            if (active && token == deploymentRequest) {
                scopeStatus.textContent = observabilityMsg().deploymentsUnavailable();
            }
            return null;
        });
    }

    /** Clears the previous scope immediately so delayed replies cannot be mistaken for current telemetry. */
    private void changeScope() {
        closeDetails();
        metrics = null;
        clearTraces();
        removeChildrenFrom(metricBody);
        refresh();
    }

    /** Clears the trace snapshot upon a scope change or an unavailable response. */
    private void clearTraces() {
        traceSamples = null;
        removeChildrenFrom(traceList);
    }

    /** Requests the two signal types independently and supersedes older requests when the selection changes. */
    private void refresh() {
        int token = ++request;
        pending = 2;
        if (metrics == null) {
            metricStatus.textContent = observabilityMsg().loading();
        }
        if (traceSamples == null) {
            traceStatus.textContent = observabilityMsg().loading();
        }
        read(token, METRICS, metricStatus, result -> {
            List<ModelNode> samples = result.get("samples").asList();
            if (!samples.equals(metrics)) {
                metrics = samples;
                renderMetrics();
            }
        }, () -> {
            metrics = null;
            removeChildrenFrom(metricBody);
        });
        read(token, TRACES, traceStatus, result -> {
            List<ModelNode> samples = result.get("samples").asList();
            if (!samples.equals(traceSamples)) {
                traceSamples = samples;
                renderTraces(samples);
            }
        }, this::clearTraces);
    }

    /** Applies only responses for the active request and reports capture failures without rendering server HTML. */
    private void read(int token, String signal, HTMLElement status, Consumer<ModelNode> onResult, Runnable onFailure) {
        Operation.Builder operation = new Operation.Builder(
                AddressTemplate.ofTrusted("/subsystem=local-observability").resolve(), "read-telemetry")
                .param("signal", signal).param("limit", MAX_SAMPLES);
        if (!scope.value.isEmpty()) {
            operation.param("deployment", scope.value);
        }
        if (METRICS.equals(signal) && !metricSource.value.isEmpty()) {
            operation.param(SOURCE, metricSource.value);
        }
        dispatcher.execute(operation.build(), false).then(result -> {
            if (active && token == request) {
                onResult.accept(result);
                long dropped = result.get("dropped").asLong(0);
                status.textContent = dropped > 0 ? observabilityMsg().dropped(dropped) : "";
                pending--;
            }
            return null;
        }).catch_(error -> {
            if (active && token == request) {
                closeDetails();
                onFailure.run();
                String description = String.valueOf(error);
                if (description.contains("WFLYCTL0313") || description.contains("Forbidden") || description.contains("Unauthorized")) {
                    status.textContent = observabilityMsg().accessDenied();
                } else if (description.contains("WFLYCTL0216") || description.contains("WFLYCTL0031")) {
                    status.textContent = observabilityMsg().unavailable();
                } else {
                    status.textContent = observabilityMsg().readFailed();
                }
                pending--;
            }
            return null;
        });
    }

    /** Groups samples by meter identity and displays matching cards in name order. */
    private void renderMetrics() {
        removeChildrenFrom(metricBody);
        if (metrics == null) {
            return;
        }
        String filter = metricFilter.value.toLowerCase();
        Map<List<String>, Map<MetricSeries, List<ModelNode>>> meters = new LinkedHashMap<>();
        for (ModelNode sample : metrics) {
            String name = sample.get(NAME).asString();
            if (sample.hasDefined("value") && Double.isFinite(sample.get("value").asDouble())) {
                MetricSeries key = new MetricSeries(name, sample.get(SOURCE).asString(),
                        optionalText(sample, "meter-type"), optionalText(sample, "temporality"),
                        sample.get("statistic").asString(), optionalText(sample, "unit"),
                        sample.hasDefined(ATTRIBUTES) ? sample.get(ATTRIBUTES) : null);
                meters.computeIfAbsent(List.of(key.name(), key.source(), key.type(), key.temporality()), ignored -> new LinkedHashMap<>())
                        .computeIfAbsent(key, ignored -> new ArrayList<>()).add(sample);
            }
        }
        List<Map<MetricSeries, List<ModelNode>>> visible = meters.entrySet().stream()
                .filter(entry -> entry.getKey().get(0).toLowerCase().contains(filter))
                .sorted(Comparator.comparing(entry -> entry.getKey().get(0), String::compareToIgnoreCase))
                .map(Map.Entry::getValue)
                .collect(Collectors.toList());
        if (visible.isEmpty()) {
            metricBody.appendChild(div().text(observabilityMsg().noMetrics()).element());
        } else {
            if (visible.size() > MAX_CARDS) {
                metricBody.appendChild(div().text(observabilityMsg().metricLimit(MAX_CARDS)).element());
            }
            HTMLElement grid = div().style("display", "grid").style("gap", "var(--pf-t--global--spacer--md)")
                    .style("grid-template-columns", "repeat(auto-fill, minmax(min(100%, 18rem), 1fr))").element();
            visible.stream().limit(MAX_CARDS)
                    .forEach(series -> grid.appendChild(ObservabilityMeters.card(series, meters.values(), this::openDetails)));
            metricBody.appendChild(grid);
        }
    }

    /** Shows a compact summary of recent traces above the metric cards. */
    private void renderTraces(List<ModelNode> spans) {
        removeChildrenFrom(traceList);
        Map<String, List<ModelNode>> traces = new LinkedHashMap<>();
        for (ModelNode sample : spans) {
            traces.computeIfAbsent(sample.get(TRACE_ID).asString(), ignored -> new ArrayList<>()).add(sample);
        }
        if (traces.isEmpty()) {
            traceList.textContent = observabilityMsg().noTraces();
            return;
        }

        HTMLElement table = ObservabilityDetails.table(observabilityMsg().trace(), observabilityMsg().started(),
                observabilityMsg().duration(), observabilityMsg().status());
        HTMLElement body = element("tbody", "");
        table.appendChild(body);
        for (Map.Entry<String, List<ModelNode>> trace : traces.entrySet()) {
            List<ModelNode> ordered = trace.getValue();
            ordered.sort(Comparator.comparingLong(sample -> sample.get(TIMESTAMP).asLong()));
            ModelNode first = ordered.get(0);
            String id = trace.getKey();
            String name = first.get(NAME).asString();
            String status = ordered.stream().anyMatch(span -> "ERROR".equals(optionalText(span, "status")))
                    ? "ERROR" : optionalText(first, "status");
            HTMLElement row = element("tr", "");
            HTMLElement identity = element("td", "");
            identity.appendChild(button(name).link().onClick((event, component) ->
                    openDetails(ObservabilityDetails.trace(id, ordered), component.element())).element());
            identity.appendChild(element("code", " " + id.substring(0, Math.min(id.length(), 8))));
            row.appendChild(identity);
            row.appendChild(element("td", date(first.get(TIMESTAMP).asLong())));
            row.appendChild(element("td", number(ObservabilityDetails.traceDuration(ordered)) + " ms"));
            row.appendChild(element("td", status));
            body.appendChild(row);
        }
        traceList.appendChild(div().style("max-height", "16rem").style("overflow", "auto").add(table).element());
    }

    /** Opens a detail snapshot and restores focus to its control when the operator closes it. */
    private void openDetails(Modal modal, HTMLElement trigger) {
        closeDetails();
        details = modal.onClose((event, closed) -> {
            details = null;
            if (active) {
                (trigger.isConnected ? trigger : scope).focus();
            }
        });
        modal.element().addEventListener("keydown", event -> keepDialogFocus(modal.element(), Js.cast(event)));
        modal.appendToBody().open();
        HTMLElement firstButton = Js.cast(modal.element().querySelector("button"));
        firstButton.focus();
    }

    /** Keeps tab navigation inside the dialog, including after switching between the chart and data tabs. */
    private static void keepDialogFocus(HTMLElement dialog, KeyboardEvent event) {
        if (!"Tab".equals(event.key)) {
            return;
        }
        var candidates = dialog.querySelectorAll("button:not([disabled]), summary, [tabindex='0']");
        HTMLElement first = null;
        HTMLElement last = null;
        for (int i = 0; i < candidates.length; i++) {
            HTMLElement control = Js.cast(candidates.item(i));
            if (control.tabIndex >= 0 && control.offsetParent != null) {
                if (first == null) {
                    first = control;
                }
                last = control;
            }
        }
        if (first != null && document.activeElement == (event.shiftKey ? first : last)) {
            event.preventDefault();
            (event.shiftKey ? last : first).focus();
        }
    }

    /** Discards the open detail snapshot when the management context changes. */
    private void closeDetails() {
        if (details != null) {
            details.close();
        }
    }

    /** Creates a native option with an explicit submitted value and a text-only label. */
    private static HTMLOptionElement option(String value, String text) {
        HTMLOptionElement option = Js.cast(element("option", text));
        option.value = value;
        return option;
    }

    /** Associates each toolbar control with a visible and accessible label. */
    private static HTMLElement field(String text, HTMLElement control) {
        HTMLElement label = element("label", "");
        label.appendChild(element("span", text + " "));
        label.appendChild(control);
        return label;
    }

    /** Creates a DOM element with text content so telemetry cannot inject markup. */
    static HTMLElement element(String tag, String text) {
        HTMLElement element = Js.cast(document.createElement(tag));
        element.textContent = text;
        return element;
    }

    /** Reads an optional field without modifying the management snapshot. */
    static String optionalText(ModelNode node, String field) {
        return node.hasDefined(field) ? node.get(field).asString() : "";
    }

}
