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
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;

import org.jboss.hal.dmr.ModelNode;
import org.jboss.hal.op.observability.ObservabilityDetails.MetricSeries;
import org.patternfly.component.card.Card;
import org.patternfly.component.modal.Modal;

import elemental2.core.JsDate;
import elemental2.dom.BaseRenderingContext2D.FillStyleUnionType;
import elemental2.dom.BaseRenderingContext2D.StrokeStyleUnionType;
import elemental2.dom.CanvasRenderingContext2D;
import elemental2.dom.CanvasDrawingStyles.SetLineDashSegmentsUnionType;
import elemental2.dom.HTMLCanvasElement;
import elemental2.dom.HTMLElement;
import elemental2.dom.MouseEvent;
import elemental2.dom.ViewCSS;
import jsinterop.base.Js;

import static elemental2.dom.DomGlobal.document;
import static elemental2.dom.DomGlobal.window;
import static org.jboss.elemento.Elements.div;
import static org.jboss.elemento.Elements.removeChildrenFrom;
import static org.jboss.hal.op.observability.ObservabilityDetails.displayUnit;
import static org.jboss.hal.op.observability.ObservabilityDetails.metricValue;
import static org.jboss.hal.op.observability.ObservabilityDetails.number;
import static org.jboss.hal.op.observability.ObservabilityMessages.observabilityMsg;
import static org.jboss.hal.op.observability.ObservabilityPage.element;
import static org.jboss.hal.op.observability.ObservabilityPage.optionalText;
import static org.patternfly.component.button.Button.button;
import static org.patternfly.component.card.CardBody.cardBody;
import static org.patternfly.component.card.CardTitle.cardTitle;

/** Renders a meter's recent time series, utilization or measured distribution. */
final class ObservabilityMeters {

    private static final String TIMESTAMP = "timestamp";
    private static final String VALUE = "value";
    private static final String START_TIME = "start-time";
    private static final String COUNT = "count";
    private static final String ACTIVE = "active";
    private static final String COUNTER = "COUNTER";
    private static final String DELTA = "DELTA";
    private static final String BUCKETS = "buckets";
    private static final String LOWER_BOUND = "lower-bound";
    private static final String UPPER_BOUND = "upper-bound";
    private static final int MAX_POINTS = 60;
    private static final String BRAND = "--pf-t--global--color--brand--default";
    private static final String TEXT = "--pf-t--global--text--color--regular";
    private static final String AXIS_LABEL = "--pf-t--global--text--color--subtle";
    private static final String GRID = "--pf-t--global--border--color--default";
    private static final List<String> COLORS = List.of("#0066cc", "#488d00", "#8f4bb8", "#b65b12", "#007a87", "#bf365c");

    private static final int MAX_BUCKET_BARS = 14;
    private static final String PERCENTILES = "percentiles";
    private static final String RATIO = "ratio";
    private static final Set<String> RATIOS = Set.of("system.cpu.usage", "process.cpu.usage", "jvm.gc.overhead",
            "jvm.memory.usage.after.gc");
    private static final Map<String, String> GAUGE_LIMITS = Map.of(
            "jvm.memory.used", "jvm.memory.max",
            "jvm.memory.committed", "jvm.memory.max",
            "jvm.buffer.memory.used", "jvm.buffer.total.capacity",
            "jvm.gc.live.data.size", "jvm.gc.max.data.size",
            "process.files.open", "process.files.max");

    /** Holds a reading or a gap on the time axis. */
    private record Reading(long time, double value) {}

    /** Names one plotted statistic and records how its line is drawn. */
    private record Line(String label, List<Reading> readings, boolean dashed) {}

    /** Defines the documented range of a single-series dial. */
    private record Dial(double min, double max, String caption) {}

    /** Represents one histogram range, with null denoting an open boundary. */
    private record Bucket(Double lower, Double upper, long count) {}

    /** Keeps the unit with the ranges so only genuinely compatible histograms are merged. */
    private record Distribution(String unit, List<Bucket> buckets) {}

    /** Opens the enlarged plot from anywhere on the card, including its keyboard-accessible title. */
    static HTMLElement card(Map<MetricSeries, List<ModelNode>> series, Collection<Map<MetricSeries, List<ModelNode>>> meters,
            BiConsumer<Modal, HTMLElement> open) {
        for (List<ModelNode> points : series.values()) {
            points.sort(Comparator.comparingLong(point -> point.get(TIMESTAMP).asLong()));
        }
        MetricSeries primary = series.keySet().stream()
                .min(Comparator.<MetricSeries>comparingInt(key -> priority(key, series.get(key))).thenComparing(MetricSeries::labelText))
                .orElseThrow();
        List<MetricSeries> selected = series.keySet().stream()
                .filter(key -> key.statistic().equals(primary.statistic()) && key.unit().equals(primary.unit()))
                .sorted(Comparator.comparing(MetricSeries::labelText)).collect(Collectors.toList());
        HTMLElement title = button(primary.name()).link().style("white-space", "normal").style("text-align", "left")
                .style("--pf-v6-c-button--m-link--Color", "var(" + TEXT + ")")
                .style("overflow-wrap", "anywhere").style("padding", "0").attr("aria-haspopup", "dialog").element();
        HTMLElement card = Card.card().css("pf-m-compact").style("cursor", "pointer")
                .style("min-height", "16rem")
                .style("--pf-v6-c-card--BorderRadius", "var(--pf-t--global--border--radius--small)")
                .addTitle(cardTitle().style("border-block-end", "1px solid var(" + GRID + ")").add(title))
                .addBody(cardBody().style("padding-block-start", "0.5rem").add(visual(primary, selected, series, meters, false)))
                .element();
        card.addEventListener("click", event -> open.accept(ObservabilityDetails.metric(primary, series,
                visual(primary, selected, series, meters, true)), title));
        return card;
    }

    /** Selects bucket counts, instantaneous readings or the primary distribution count. */
    private static int priority(MetricSeries key, List<ModelNode> points) {
        if (hasBuckets(latest(points))) {
            return 0;
        }
        return switch (key.statistic()) {
            case VALUE, ACTIVE -> 1;
            case COUNT -> 2;
            default -> 3;
        };
    }

    /** Chooses a chart from the available statistics before falling back to the instrument type. */
    private static HTMLElement visual(MetricSeries key, List<MetricSeries> selected, Map<MetricSeries, List<ModelNode>> series,
            Collection<Map<MetricSeries, List<ModelNode>>> meters, boolean expanded) {
        HTMLElement view = div().style("min-width", "0").style("font-size", "0.875rem").element();
        Distribution distribution = buckets(selected, series);
        if (distribution != null) {
            if (expanded && selected.size() > 1) {
                for (MetricSeries item : selected) {
                    view.appendChild(element("h4", label(item)));
                    view.appendChild(visual(item, List.of(item), series, meters, true));
                }
                return view;
            }
            view.appendChild(histogram(distribution, expanded));
            if (expanded) {
                List<ModelNode> samples = series.get(key);
                List<String> summary = new ArrayList<>();
                for (double rank : percentileRanks(samples)) {
                    double value = lastValue(percentileReadings(samples, rank));
                    if (Double.isFinite(value)) {
                        summary.add(rankLabel(rank) + " " + format(value, unitOfPercentiles(latest(samples))));
                    }
                }
                if (!summary.isEmpty()) {
                    view.appendChild(element("p", String.join(" · ", summary)));
                }
            }
            return view;
        }
        List<ModelNode> primary = series.get(key);
        List<Line> lines = new ArrayList<>();
        String unit = RATIOS.contains(key.name()) ? RATIO : key.unit();
        String caption;
        boolean step = false;
        Dial dial = null;
        boolean distributionCount = COUNT.equals(key.statistic())
                && ("TIMER".equals(key.type()) || "DISTRIBUTION_SUMMARY".equals(key.type()));
        String amountUnit = distributionCount ? distributionUnit(selected, series) : null;
        if (amountUnit != null) {
            unit = amountUnit;
            caption = distributionLines(selected, series, unit, lines);
        } else if (COUNTER.equals(key.type()) || distributionCount) {
            unit = displayUnit(unit);
            boolean unitless = unit.isEmpty() || "1".equals(unit);
            caption = observabilityMsg().rate(unitless ? observabilityMsg().events() : unit);
            unit = (unitless ? observabilityMsg().events().toLowerCase() : unit) + "/s";
            for (MetricSeries item : selected) {
                lines.add(new Line(label(item), rates(series.get(item), DELTA.equals(item.temporality())), false));
            }
        } else {
            step = ACTIVE.equals(key.statistic()) || latest(primary).hasDefined("discrete")
                    && latest(primary).get("discrete").asBoolean();
            for (MetricSeries item : selected) {
                lines.add(new Line(label(item), readings(series.get(item)), false));
            }
            if (ACTIVE.equals(key.statistic())) {
                caption = observabilityMsg().activeTasks();
            } else if (DELTA.equals(key.temporality()) && VALUE.equals(key.statistic())) {
                caption = observabilityMsg().intervalChange();
            } else {
                dial = selected.size() == 1 ? gaugeScale(key, unit, lines.get(0).readings(), meters) : null;
                caption = dial == null ? observabilityMsg().currentValue() : dial.caption();
            }
        }
        if (expanded && selected.size() == 1 && dial == null) {
            Line readout = amountUnit == null ? lines.get(0) : lines.stream()
                    .filter(line -> observabilityMsg().mean().equals(line.label())).findFirst().orElse(null);
            double current = readout == null ? Double.NaN : lastValue(readout.readings());
            if (Double.isFinite(current)) {
                caption += " · " + format(current, unit);
            }
        }
        if (expanded) {
            view.appendChild(element("p", caption));
        }
        view.appendChild(trend(key.name(), caption, lines, step, dial, unit, expanded));
        if (expanded && dial == null && lines.size() > 1) {
            view.appendChild(legend(lines));
        }
        return view;
    }

    /** Uses the first measured amount unit across the compatible tag sets. */
    private static String distributionUnit(List<MetricSeries> selected, Map<MetricSeries, List<ModelNode>> series) {
        for (MetricSeries key : selected) {
            MetricSeries amount = related(key, series, "total", "sum", "max");
            if (amount != null) {
                return amount.unit();
            }
            for (ModelNode sample : series.get(key)) {
                if (sample.hasDefined(PERCENTILES)) {
                    return unitOfPercentiles(sample);
                }
            }
        }
        return null;
    }

    /** Adds the mean and every available companion statistic for each tag set. */
    private static String distributionLines(List<MetricSeries> selected, Map<MetricSeries, List<ModelNode>> series,
            String unit, List<Line> lines) {
        boolean maxima = false;
        boolean percentiles = false;
        for (MetricSeries key : selected) {
            List<ModelNode> samples = series.get(key);
            String tag = selected.size() == 1 ? "" : label(key) + " · ";
            MetricSeries total = related(key, series, "total", "sum");
            if (total != null && unit.equals(total.unit())) {
                lines.add(new Line(tag + observabilityMsg().mean(), means(samples, series.get(total), DELTA.equals(key.temporality())), false));
            }
            MetricSeries max = related(key, series, "max");
            if (max != null && unit.equals(max.unit())) {
                lines.add(new Line(tag + observabilityMsg().maximum(), readings(series.get(max)), true));
                maxima = true;
            }
            for (double rank : percentileRanks(samples)) {
                lines.add(new Line(tag + rankLabel(rank), percentileReadings(samples, rank), false));
                percentiles = true;
            }
        }
        if (percentiles) {
            return observabilityMsg().withPercentiles(maxima ? observabilityMsg().meanMax() : observabilityMsg().mean());
        }
        return maxima ? observabilityMsg().meanAndMax() : observabilityMsg().meanOnly();
    }

    /** Matches companion statistics to an instrument's tag dimensions. */
    private static MetricSeries related(MetricSeries key, Map<MetricSeries, List<ModelNode>> series, String... statistics) {
        List<String> names = List.of(statistics);
        return series.keySet().stream().filter(candidate -> names.contains(candidate.statistic())
                && Objects.equals(key.attributes(), candidate.attributes())).findFirst().orElse(null);
    }

    /** Keeps the captured numeric reading at its original timestamp. */
    private static List<Reading> readings(List<ModelNode> samples) {
        return samples.stream().map(sample -> new Reading(sample.get(TIMESTAMP).asLong(), sample.get(VALUE).asDouble()))
                .collect(Collectors.toList());
    }

    /** Returns reported percentile ranks in ascending order. */
    private static List<Double> percentileRanks(List<ModelNode> samples) {
        return samples.stream().filter(sample -> sample.hasDefined(PERCENTILES))
                .flatMap(sample -> sample.get(PERCENTILES).asList().stream()).map(point -> point.get("rank").asDouble())
                .distinct().sorted().collect(Collectors.toList());
    }

    /** Plots only values actually published for the requested rank. */
    private static List<Reading> percentileReadings(List<ModelNode> samples, double rank) {
        List<Reading> points = new ArrayList<>();
        for (ModelNode sample : samples) {
            double value = sample.hasDefined(PERCENTILES) ? sample.get(PERCENTILES).asList().stream()
                    .filter(point -> point.get("rank").asDouble() == rank)
                    .mapToDouble(point -> point.get(VALUE).asDouble()).findFirst().orElse(Double.NaN) : Double.NaN;
            points.add(new Reading(sample.get(TIMESTAMP).asLong(), value));
        }
        return points;
    }

    /** Reads the unit reported with a captured percentile. */
    private static String unitOfPercentiles(ModelNode sample) {
        return optionalText(sample, "percentile-unit");
    }

    /** Formats fractional quantile ranks without assuming integer percentiles. */
    private static String rankLabel(double rank) {
        return "p" + number(rank * 100);
    }

    /** Plots normalized rates at interval ends and represents a cumulative reset as zero. */
    private static List<Reading> rates(List<ModelNode> samples, boolean delta) {
        List<Reading> rates = new ArrayList<>();
        ModelNode previous = null;
        for (ModelNode sample : samples) {
            long end = sample.get(TIMESTAMP).asLong();
            long start = delta ? startTime(sample, end) : previous == null ? end : previous.get(TIMESTAMP).asLong();
            double count = difference(sample, previous, delta);
            if (!delta && previous != null && startTime(sample, 0) != startTime(previous, 0)) {
                count = 0;
            }
            if (end > start && Double.isFinite(count)) {
                rates.add(new Reading(end, Math.max(0, count) / ((end - start) / 1000.0)));
            }
            previous = sample;
        }
        return rates;
    }

    /** Calculates interval averages from matched cumulative or delta count and amount samples. */
    private static List<Reading> means(List<ModelNode> counts, List<ModelNode> totals, boolean delta) {
        Map<Long, ModelNode> totalsByTime = new HashMap<>();
        for (ModelNode total : totals) {
            totalsByTime.put(total.get(TIMESTAMP).asLong(), total);
        }
        List<Reading> means = new ArrayList<>();
        ModelNode previousCount = null;
        ModelNode previousTotal = null;
        for (ModelNode count : counts) {
            long time = count.get(TIMESTAMP).asLong();
            ModelNode total = totalsByTime.get(time);
            double events = difference(count, previousCount, delta);
            double amount = total == null ? Double.NaN : difference(total, previousTotal, delta);
            means.add(new Reading(time, events > 0 ? amount / events : Double.NaN));
            previousCount = count;
            previousTotal = total;
        }
        return means;
    }

    /** Returns an interval difference only within the same cumulative sequence. */
    private static double difference(ModelNode point, ModelNode previous, boolean delta) {
        double value = point.get(VALUE).asDouble();
        if (delta) {
            return value;
        }
        if (previous == null || point.get(TIMESTAMP).asLong() <= previous.get(TIMESTAMP).asLong()
                || startTime(point, 0) != startTime(previous, 0)) {
            return Double.NaN;
        }
        return value - previous.get(VALUE).asDouble();
    }

    /** Reads the optional SDK start time without modifying the recorded sample. */
    private static long startTime(ModelNode sample, long fallback) {
        return sample.hasDefined(START_TIME) ? sample.get(START_TIME).asLong() : fallback;
    }

    /** Provides a compact legend in the expanded chart. */
    private static HTMLElement legend(List<Line> lines) {
        HTMLElement legend = div().style("display", "flex").style("flex-wrap", "wrap").style("gap", "0.5rem 1rem").element();
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            legend.appendChild(plotKey(line.label(), color(i), line.dashed()));
        }
        return legend;
    }

    /** Pairs readable text with the matching plot color and line pattern. */
    private static HTMLElement plotKey(String label, String color, boolean dashed) {
        return div().style("display", "flex").style("align-items", "center").style("gap", "0.375rem")
                .add(div().attr("aria-hidden", "true").style("width", "0.75rem").style("flex-shrink", "0")
                        .style("border-top", "2px " + (dashed ? "dashed " : "solid ") + color))
                .add(element("span", label)).element();
    }

    /** Uses the percentage scale, a matching resource ceiling or a rounded observed range. */
    private static Dial gaugeScale(MetricSeries key, String unit, List<Reading> readings,
            Collection<Map<MetricSeries, List<ModelNode>>> meters) {
        if (readings.isEmpty()) {
            return null;
        }
        if (RATIO.equals(unit)) {
            return new Dial(0, 1, observabilityMsg().ratioScale());
        }
        String companion = GAUGE_LIMITS.get(key.name());
        if (companion != null) {
            double maximum = meters.stream().flatMap(meter -> meter.entrySet().stream())
                    .filter(entry -> companion.equals(entry.getKey().name()) && key.source().equals(entry.getKey().source())
                            && VALUE.equals(entry.getKey().statistic()) && key.unit().equals(entry.getKey().unit())
                            && Objects.equals(key.attributes(), entry.getKey().attributes()))
                    .flatMap(entry -> entry.getValue().stream())
                    .max(Comparator.comparingLong(point -> point.get(TIMESTAMP).asLong()))
                    .map(point -> point.get(VALUE).asDouble()).orElse(0.0);
            if (maximum > 0) {
                return new Dial(0, maximum, observabilityMsg().companionScale(companion));
            }
        }
        double low = Math.min(0, readings.stream().mapToDouble(Reading::value).min().orElse(0));
        double high = readings.stream().mapToDouble(Reading::value).max().orElse(0);
        double magnitude = Math.pow(10, Math.floor(Math.log10(high)));
        double scaled = high / magnitude;
        double ceiling = (scaled <= 1 ? 1 : scaled <= 2 ? 2 : scaled <= 5 ? 5 : 10) * magnitude;
        return new Dial(low, high <= 0 ? 1 : Double.isFinite(ceiling) && ceiling > 0 ? ceiling : high,
                observabilityMsg().utilization());
    }

    /** Draws the plotted readings and adds hover details in the expanded chart. */
    private static HTMLElement trend(String name, String caption, List<Line> lines, boolean step, Dial dial, String unit,
            boolean expanded) {
        List<Line> plotted = lines.stream().map(line -> new Line(line.label(),
                line.readings().subList(Math.max(0, line.readings().size() - MAX_POINTS), line.readings().size()), line.dashed()))
                .collect(Collectors.toList());
        long first = Long.MAX_VALUE;
        long last = Long.MIN_VALUE;
        double low = 0;
        double high = 0;
        boolean hasValues = false;
        for (Line line : plotted) {
            for (Reading point : line.readings()) {
                first = Math.min(first, point.time());
                last = Math.max(last, point.time());
                if (Double.isFinite(point.value())) {
                    low = Math.min(low, point.value());
                    high = Math.max(high, point.value());
                    hasValues = true;
                }
            }
        }
        if (!hasValues) {
            return element("div", observabilityMsg().incompleteInterval());
        }
        HTMLElement graph = div().style("display", "flex").style("align-items", "center").style("gap", "0.5rem").element();
        if (dial != null) {
            graph.appendChild(gauge(lastValue(plotted.get(0).readings()), dial, unit));
        }
        int width = dial == null ? 420 : 300;
        HTMLCanvasElement canvas = canvas(expanded ? width + 180 : width, expanded ? 192 : 240, name + " · " + caption);
        HTMLElement chart = div().style("flex", "1 1 0").style("min-width", "0").style("position", "relative").element();
        chart.appendChild(canvas);
        CanvasRenderingContext2D context = Js.cast(canvas.getContext("2d"));
        if (context != null) {
            double maximum = high == low ? high + 1 : high;
            int left = drawTrend(context, canvas.width, canvas.height, plotted, first, last, low, maximum, step, unit);
            if (expanded) {
                axisTooltip(chart, canvas, plotted, first, last, left, unit);
            }
        }
        graph.appendChild(chart);
        return graph;
    }

    /** Draws the labeled time axes, including sparse points and dashed maxima. */
    private static int drawTrend(CanvasRenderingContext2D context, int width, int height, List<Line> plotted,
            long first, long last, double low, double high, boolean step, String unit) {
        int top = 12;
        int bottom = height - 35;
        int right = width - 15;
        context.font = "18px sans-serif";
        double labelWidth = Math.max(context.measureText(format(high, unit)).width, context.measureText(format(low, unit)).width);
        int left = (int) Math.min(width / 3.0, labelWidth) + 17;
        context.fillStyle = FillStyleUnionType.of(css(AXIS_LABEL, "#4d4d4d"));
        context.strokeStyle = StrokeStyleUnionType.of(css(GRID, "#d2d2d2"));
        context.textAlign = "right";
        context.beginPath();
        for (int tick = 0; tick <= 4; tick++) {
            double y = bottom - (bottom - top) * tick / 4.0;
            context.moveTo(left, y);
            context.lineTo(right, y);
            context.fillText(format(low * (1 - tick / 4.0) + high * tick / 4.0, unit), left - 7, y + 5, left - 10);
        }
        context.stroke();
        long elapsed = last - first;
        boolean includeSeconds = elapsed < 240_000;
        double timeLabelWidth = context.measureText(includeSeconds ? "00:00:00" : "00:00").width;
        int room = Math.max(1, (int) ((right - left) / (1.5 * timeLabelWidth + 8)));
        int intervals = (int) Math.min(Math.min(4, room), elapsed / (includeSeconds ? 1_000 : 60_000));
        context.strokeStyle = StrokeStyleUnionType.of(css(AXIS_LABEL, "#4d4d4d"));
        context.beginPath();
        context.moveTo(left, bottom);
        context.lineTo(right, bottom);
        for (int tick = 0; tick <= intervals; tick++) {
            double fraction = tick / (double) Math.max(1, intervals);
            double x = left + (right - left) * fraction;
            context.moveTo(x, bottom);
            context.lineTo(x, bottom + 5);
            context.textAlign = tick == 0 ? "left" : tick == intervals ? "right" : "center";
            context.fillText(clockTime(first + Math.round(elapsed * fraction), includeSeconds), x, height - 10);
        }
        context.stroke();
        context.lineWidth = 2.5;
        double scale = Double.isFinite(high - low) ? 1 : 0.5;
        double extent = high * scale - low * scale;
        double pixelsPerMillis = (right - left) / (double) Math.max(1, last - first);
        for (int index = 0; index < plotted.size(); index++) {
            Line line = plotted.get(index);
            String color = color(index);
            context.strokeStyle = StrokeStyleUnionType.of(color);
            context.fillStyle = FillStyleUnionType.of(color);
            context.setLineDash(SetLineDashSegmentsUnionType.of(line.dashed() ? new double[] { 8, 4 } : new double[0]));
            context.beginPath();
            double previousY = Double.NaN;
            for (Reading point : line.readings()) {
                if (!Double.isFinite(point.value())) {
                    previousY = Double.NaN;
                    continue;
                }
                double x = left + (point.time() - first) * pixelsPerMillis;
                double position = (point.value() * scale - low * scale) / extent;
                double y = Math.max(top, Math.min(bottom, bottom - (bottom - top) * position));
                if (Double.isNaN(previousY)) {
                    context.moveTo(x, y);
                    context.fillRect(x - 2, y - 2, 4, 4);
                } else {
                    if (step) {
                        context.lineTo(x, previousY);
                    }
                    context.lineTo(x, y);
                }
                previousY = y;
            }
            context.stroke();
        }
        return left;
    }

    /** Creates a readout that stays above the chart without intercepting pointer events. */
    private static HTMLElement plotTooltip() {
        return div().attr("aria-hidden", "true").style("display", "none").style("position", "absolute")
                .style("top", "0").style("right", "0").style("max-width", "95%").style("z-index", "1")
                .style("overflow-wrap", "anywhere").style("pointer-events", "none").style("padding", "0.25rem 0.5rem")
                .style("background", "var(--pf-t--global--background--color--primary--default)")
                .style("border", "1px solid var(" + GRID + ")").element();
    }

    /** Reveals the color and value of each available series at the nearest timestamp. */
    private static void axisTooltip(HTMLElement chart, HTMLCanvasElement canvas, List<Line> lines,
            long first, long last, int left, String unit) {
        HTMLElement tooltip = plotTooltip();
        HTMLElement timestamp = element("div", "");
        HTMLElement values = div().element();
        tooltip.appendChild(timestamp);
        tooltip.appendChild(values);
        chart.appendChild(tooltip);
        canvas.addEventListener("mousemove", event -> {
            MouseEvent mouse = Js.cast(event);
            double position = mouse.offsetX * canvas.width / Math.max(1, canvas.getBoundingClientRect().width);
            double fraction = Math.max(0, Math.min(1, (position - left) / (canvas.width - 15 - left)));
            long time = first + Math.round(fraction * (last - first));
            long nearest = lines.stream().flatMap(line -> line.readings().stream())
                    .min(Comparator.comparingLong(point -> Math.abs(point.time() - time))).map(Reading::time).orElse(time);
            timestamp.textContent = clockTime(nearest, true);
            removeChildrenFrom(values);
            for (int i = 0; i < lines.size(); i++) {
                Line line = lines.get(i);
                Reading reading = line.readings().stream().filter(point -> point.time() == nearest && Double.isFinite(point.value()))
                        .findFirst().orElse(null);
                if (reading != null) {
                    values.appendChild(plotKey(line.label() + " · " + format(reading.value(), unit), color(i), line.dashed()));
                }
            }
            tooltip.style.setProperty("display", values.firstChild == null ? "none" : "block");
        });
        canvas.addEventListener("mouseleave", event -> tooltip.style.setProperty("display", "none"));
    }

    /** Draws the latest reading against the same bounds stated on the card. */
    private static HTMLElement gauge(double current, Dial bounds, String unit) {
        String value = format(current, unit);
        String min = format(bounds.min(), unit);
        String max = format(bounds.max(), unit);
        HTMLCanvasElement dial = canvas(180, 115, observabilityMsg().utilizationReading(value, min, max));
        dial.style.setProperty("width", "32%");
        CanvasRenderingContext2D context = Js.cast(dial.getContext("2d"));
        if (context != null) {
            context.lineWidth = 9;
            context.strokeStyle = StrokeStyleUnionType.of(css(GRID, "#d2d2d2"));
            context.beginPath();
            context.arc(90, 86, 74, Math.PI, 2 * Math.PI);
            context.stroke();
            double scale = Double.isFinite(bounds.max() - bounds.min()) ? 1 : 0.5;
            double ratio = (current * scale - bounds.min() * scale) / (bounds.max() * scale - bounds.min() * scale);
            if (ratio > 0) {
                context.strokeStyle = StrokeStyleUnionType.of(color(0));
                context.beginPath();
                context.arc(90, 86, 74, Math.PI, Math.PI * (1 + Math.min(1, ratio)));
                context.stroke();
            }
            context.fillStyle = FillStyleUnionType.of(css(TEXT, "#333333"));
            context.textAlign = "center";
            context.font = "bold 20px sans-serif";
            context.fillText(value, 90, 77, 115);
            context.font = "14px sans-serif";
            context.fillText(min, 31, 106, 58);
            context.fillText(max, 149, 106, 58);
        }
        return dial;
    }

    /** A histogram needs at least one explicit boundary to distinguish its ranges. */
    private static boolean hasBuckets(ModelNode sample) {
        return sample.hasDefined(BUCKETS) && sample.get(BUCKETS).asList().stream()
                .anyMatch(bucket -> bucket.hasDefined(LOWER_BOUND) || bucket.hasDefined(UPPER_BOUND));
    }

    /** Combines the latest counts from tag sets that share the same units and boundaries. */
    private static Distribution buckets(List<MetricSeries> selected, Map<MetricSeries, List<ModelNode>> series) {
        Distribution combined = null;
        for (MetricSeries key : selected) {
            ModelNode sample = latest(series.get(key));
            if (!hasBuckets(sample)) {
                continue;
            }
            String unit = optionalText(sample, "bucket-unit");
            List<Bucket> ranges = new ArrayList<>();
            Double previous = null;
            for (ModelNode bucket : sample.get(BUCKETS).asList()) {
                Double lower = bucket.hasDefined(LOWER_BOUND) ? Double.valueOf(bucket.get(LOWER_BOUND).asDouble()) : previous;
                Double upper = bucket.hasDefined(UPPER_BOUND) ? Double.valueOf(bucket.get(UPPER_BOUND).asDouble()) : null;
                ranges.add(new Bucket(lower, upper, bucket.get(COUNT).asLong()));
                previous = upper;
            }
            if (combined == null) {
                combined = new Distribution(unit, ranges);
            } else if (unit.equals(combined.unit()) && sameRanges(combined.buckets(), ranges)) {
                for (int index = 0; index < ranges.size(); index++) {
                    Bucket prior = combined.buckets().get(index);
                    combined.buckets().set(index, new Bucket(prior.lower(), prior.upper(), prior.count() + ranges.get(index).count()));
                }
            }
        }
        return combined;
    }

    /** Keeps buckets with incompatible layouts from being added together. */
    private static boolean sameRanges(List<Bucket> left, List<Bucket> right) {
        if (left.size() != right.size()) {
            return false;
        }
        for (int i = 0; i < left.size(); i++) {
            if (!Objects.equals(left.get(i).lower(), right.get(i).lower())
                    || !Objects.equals(left.get(i).upper(), right.get(i).upper())) {
                return false;
            }
        }
        return true;
    }

    /** Trims empty ends and combines neighboring ranges so the card remains readable. */
    private static List<Bucket> fitBuckets(List<Bucket> buckets) {
        int first = 0;
        int last = buckets.size();
        while (first < last && buckets.get(first).count() == 0) {
            first++;
        }
        while (last > first && buckets.get(last - 1).count() == 0) {
            last--;
        }
        int groupSize = (last - first + MAX_BUCKET_BARS - 1) / MAX_BUCKET_BARS;
        List<Bucket> fitted = new ArrayList<>();
        for (int index = first; index < last; index += groupSize) {
            int end = Math.min(index + groupSize, last);
            long total = buckets.subList(index, end).stream().mapToLong(Bucket::count).sum();
            fitted.add(new Bucket(buckets.get(index).lower(), buckets.get(end - 1).upper(), total));
        }
        return fitted;
    }

    /** Draws labeled bucket bars and shows the exact count for the hovered bar in the expanded view. */
    private static HTMLElement histogram(Distribution distribution, boolean expanded) {
        List<Bucket> buckets = fitBuckets(distribution.buckets());
        long max = buckets.stream().mapToLong(Bucket::count).max().orElse(0);
        long step = 1 + (max - 1) / 4;
        int ticks = (int) Math.ceil((double) max / step);
        double end = Math.max(1, ticks * (double) step);
        String columns = "minmax(0, min(40%, 8rem)) minmax(0, 1fr)";
        String gridline = "var(" + GRID + ")";
        String barColor = "var(" + BRAND + ")";
        HTMLElement view = div().style("position", "relative").element();
        HTMLElement tooltip = expanded ? plotTooltip() : null;
        if (expanded) {
            long total = buckets.stream().mapToLong(Bucket::count).sum();
            view.appendChild(div().style("display", "flex").style("justify-content", "space-between").style("gap", "0.5rem")
                    .add(element("span", observabilityMsg().recordingsPerBucket()))
                    .add(element("strong", total > 0 ? observabilityMsg().recorded(total) : "")).element());
        }
        HTMLElement graph = div().style("max-height", expanded ? "50vh" : "13rem").style("overflow", "auto")
                .style("padding-block-start", "0.25rem").style("font-size", "0.75rem")
                .style("color", "var(" + AXIS_LABEL + ")").element();
        HTMLElement rows = div().attr("role", "list").element();
        for (Bucket bucket : buckets) {
            String count = observabilityMsg().recorded(bucket.count());
            String range = range(bucket, distribution.unit());
            HTMLElement row = div().attr("role", "listitem").style("display", "grid")
                    .style("grid-template-columns", columns)
                    .style("align-items", "center").style("gap", "0.5rem")
                    .add(div().style("text-align", "end").style("overflow-wrap", "anywhere")
                            .add(element("span", range))
                            .add(div().css("pf-v6-screen-reader").text(count)))
                    .add(div().attr("aria-hidden", "true").style("min-height", "2rem").style("padding-block", "0.25rem")
                            .style("border-inline-end", "1px solid " + gridline)
                            .style("background-image", "linear-gradient(to right, " + gridline + " 1px, transparent 1px)")
                            .style("background-size", (100.0 / ticks) + "% 100%")
                            .add(div().style("height", "1.5rem").style("width", (100.0 * bucket.count() / end) + "%")
                                    .style("background", barColor)))
                    .element();
            if (tooltip != null) {
                row.addEventListener("mouseenter", event -> {
                    removeChildrenFrom(tooltip);
                    tooltip.appendChild(plotKey(range + " · " + count, barColor, false));
                    tooltip.style.setProperty("display", "block");
                });
                row.addEventListener("mouseleave", event -> tooltip.style.setProperty("display", "none"));
            }
            rows.appendChild(row);
        }
        graph.appendChild(rows);
        HTMLElement scale = div().style("grid-column", "2").style("position", "relative").style("height", "1.5rem")
                .style("border-block-start", "1px solid " + gridline).element();
        for (int tick = 0; tick <= ticks; tick++) {
            HTMLElement label = element("span", number(tick * (double) step));
            label.style.setProperty("position", "absolute");
            label.style.setProperty("left", (100.0 * tick / Math.max(1, ticks)) + "%");
            label.style.setProperty("transform", tick == 0 ? "none" : tick == ticks ? "translateX(-100%)" : "translateX(-50%)");
            scale.appendChild(label);
        }
        graph.appendChild(div().style("display", "grid").style("grid-template-columns", columns).style("gap", "0.5rem")
                .style("position", "sticky").style("bottom", "0")
                .style("background", "var(--pf-t--global--background--color--primary--default)")
                .add(scale).element());
        view.appendChild(graph);
        if (tooltip != null) {
            view.appendChild(tooltip);
        }
        return view;
    }

    /** Formats open or closed numeric ranges in the histogram's unit. */
    private static String range(Bucket bucket, String unit) {
        if (bucket.lower() == null) {
            return bucket.upper() == null ? observabilityMsg().allValues() : "≤ " + format(bucket.upper(), unit);
        }
        String lower = format(bucket.lower(), unit);
        if (bucket.upper() == null) {
            return "> " + lower;
        }
        return bucket.lower().equals(bucket.upper()) ? lower : lower + " – " + format(bucket.upper(), unit);
    }

    /** Formats chart values consistently across the axes, hover readings, dials and captions. */
    private static String format(double value, String unit) {
        unit = displayUnit(unit);
        return switch (unit) {
            case RATIO -> number(value * 100) + "%";
            case "s", "second", "seconds" -> duration(value);
            case "ms", "millisecond", "milliseconds" -> duration(value / 1e3);
            case "ns", "nanosecond", "nanoseconds" -> duration(value / 1e9);
            case "By", "byte", "bytes" -> bytes(value);
            case "By/s", "byte/s", "bytes/s" -> bytes(value) + "/s";
            case "1" -> number(value);
            default -> metricValue(value, unit);
        };
    }

    /** Displays short durations in units appropriate to their magnitude. */
    private static String duration(double seconds) {
        double magnitude = Math.abs(seconds);
        if (magnitude == 0) {
            return "0";
        }
        if (magnitude < 1e-3) {
            return metricValue(seconds * 1e6, "µs");
        }
        if (magnitude < 1) {
            return metricValue(seconds * 1e3, "ms");
        }
        return magnitude < 60 ? metricValue(seconds, "s") : metricValue(seconds / 60, "min");
    }

    /** Uses binary units for memory and byte-size readings. */
    private static String bytes(double value) {
        List<String> units = List.of("B", "KiB", "MiB", "GiB", "TiB");
        int index = 0;
        while (Math.abs(value) >= 1024 && index < units.size() - 1) {
            value /= 1024;
            index++;
        }
        return metricValue(value, units.get(index));
    }

    /** Names a tag set in the expanded chart and hover readings. */
    private static String label(MetricSeries key) {
        String labels = key.labelText();
        return labels.isEmpty() ? observabilityMsg().noLabels() : labels;
    }

    /** Finds the latest actual reading, even if the last interval was empty. */
    private static double lastValue(List<Reading> readings) {
        for (int i = readings.size() - 1; i >= 0; i--) {
            double value = readings.get(i).value();
            if (Double.isFinite(value)) {
                return value;
            }
        }
        return Double.NaN;
    }

    /** Returns the newest point from a chronologically ordered capture series. */
    private static ModelNode latest(List<ModelNode> points) {
        return points.get(points.size() - 1);
    }

    /** Provides a responsive drawing surface with a name for assistive technology. */
    private static HTMLCanvasElement canvas(int width, int height, String name) {
        HTMLCanvasElement canvas = Js.cast(element("canvas", ""));
        canvas.width = width;
        canvas.height = height;
        canvas.style.setProperty("width", "100%");
        canvas.style.setProperty("height", "auto");
        canvas.setAttribute("role", "img");
        canvas.setAttribute("aria-label", name);
        return canvas;
    }

    /** Uses the same color in the plot, legend and tooltip. */
    private static String color(int index) {
        if (index == 0) {
            return css(BRAND, COLORS.get(0));
        }
        return index < COLORS.size() ? COLORS.get(index) : "hsl(" + (index * 137 % 360) + ", 65%, 40%)";
    }

    /** Reads the active PatternFly color for charts drawn on canvas. */
    private static String css(String token, String fallback) {
        String value = Js.<ViewCSS>uncheckedCast(window).getComputedStyle(document.body).getPropertyValue(token).trim();
        return value.isEmpty() ? fallback : value;
    }

    /** Formats axis ticks in the operator's local time zone. */
    private static String clockTime(long timestamp, boolean includeSeconds) {
        JsDate date = new JsDate((double) timestamp);
        String time = twoDigits((int) date.getHours()) + ":" + twoDigits((int) date.getMinutes());
        return includeSeconds ? time + ":" + twoDigits((int) date.getSeconds()) : time;
    }

    /** Pads a clock component so adjacent tick labels stay aligned. */
    private static String twoDigits(int value) {
        return (value < 10 ? "0" : "") + value;
    }
}
