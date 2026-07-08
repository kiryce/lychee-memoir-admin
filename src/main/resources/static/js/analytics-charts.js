(function () {
  const dataNode = document.getElementById("analytics-chart-data");
  if (!dataNode || !window.Chart) {
    return;
  }

  let data;
  try {
    data = JSON.parse(dataNode.textContent || "{}");
  } catch (error) {
    data = {};
  }

  const colors = {
    blue: "#2563eb",
    green: "#0f766e",
    red: "#e23d35",
    amber: "#d97706",
    slate: "#64748b",
    violet: "#7c3aed",
    cyan: "#0891b2"
  };

  Chart.defaults.font.family = '-apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif';
  Chart.defaults.color = "#4b5563";
  Chart.defaults.plugins.legend.labels.boxWidth = 10;
  Chart.defaults.plugins.legend.labels.boxHeight = 10;

  function yuan(cents) {
    return "¥" + (Number(cents || 0) / 100).toFixed(2);
  }

  function value(row, key) {
    return Number(row && row[key] ? row[key] : 0);
  }

  function hasData(rows, keys) {
    return Array.isArray(rows) && rows.some((row) => keys.some((key) => value(row, key) > 0));
  }

  function toggleEmpty(canvasId, emptyId, rows, keys) {
    const canvas = document.getElementById(canvasId);
    const empty = document.getElementById(emptyId);
    const visible = hasData(rows, keys);
    if (canvas) {
      const holder = canvas.closest(".chart-canvas");
      if (holder) {
        holder.hidden = !visible;
      } else {
        canvas.hidden = !visible;
      }
    }
    if (empty) {
      empty.hidden = visible;
    }
    return visible && canvas;
  }

  function labels(rows) {
    return rows.map((row) => row.label || "-");
  }

  function baseOptions(extra) {
    return Object.assign({
      responsive: true,
      maintainAspectRatio: false,
      interaction: { mode: "index", intersect: false },
      plugins: {
        legend: { position: "bottom" },
        tooltip: { padding: 10 }
      }
    }, extra || {});
  }

  function renderTrend() {
    const rows = data.trend || [];
    const canvas = toggleEmpty("analyticsTrendChart", "analyticsTrendEmpty", rows, ["visitors", "aiRuns", "revenueCents", "postShareOpens"]);
    if (!canvas) return;
    new Chart(canvas, {
      type: "bar",
      data: {
        labels: labels(rows),
        datasets: [
          {
            type: "line",
            label: "访客",
            data: rows.map((row) => value(row, "visitors")),
            borderColor: colors.blue,
            backgroundColor: "rgba(37, 99, 235, .12)",
            borderWidth: 2.5,
            pointRadius: 2,
            tension: 0.34,
            yAxisID: "count"
          },
          {
            type: "line",
            label: "AI 运行",
            data: rows.map((row) => value(row, "aiRuns")),
            borderColor: colors.green,
            backgroundColor: "rgba(15, 118, 110, .12)",
            borderWidth: 2.5,
            pointRadius: 2,
            tension: 0.34,
            yAxisID: "count"
          },
          {
            type: "line",
            label: "分享访问",
            data: rows.map((row) => value(row, "postShareOpens")),
            borderColor: colors.violet,
            backgroundColor: "rgba(124, 58, 237, .12)",
            borderWidth: 2.5,
            pointRadius: 2,
            tension: 0.34,
            yAxisID: "count"
          },
          {
            label: "收入",
            data: rows.map((row) => value(row, "revenueCents")),
            backgroundColor: "rgba(226, 61, 53, .22)",
            borderColor: colors.red,
            borderWidth: 1,
            borderRadius: 5,
            yAxisID: "money"
          }
        ]
      },
      options: baseOptions({
        scales: {
          count: { beginAtZero: true, grid: { color: "#edf0f3" } },
          money: {
            beginAtZero: true,
            position: "right",
            grid: { drawOnChartArea: false },
            ticks: { callback: yuan }
          }
        },
        plugins: {
          legend: { position: "bottom" },
          tooltip: {
            padding: 10,
            callbacks: {
              label(context) {
                const label = context.dataset.label || "";
                return label === "收入"
                  ? `${label}: ${yuan(context.parsed.y)}`
                  : `${label}: ${context.parsed.y}`;
              }
            }
          }
        }
      })
    });
  }

  function renderFunnel() {
    const rows = data.funnel || [];
    const canvas = toggleEmpty("analyticsFunnelChart", "analyticsFunnelEmpty", rows, ["base", "converted"]);
    if (!canvas) return;
    new Chart(canvas, {
      type: "bar",
      data: {
        labels: labels(rows),
        datasets: [
          {
            label: "基数",
            data: rows.map((row) => value(row, "base")),
            backgroundColor: "rgba(100, 116, 139, .16)",
            borderColor: "rgba(100, 116, 139, .5)",
            borderWidth: 1,
            borderRadius: 5
          },
          {
            label: "转化",
            data: rows.map((row) => value(row, "converted")),
            backgroundColor: "rgba(226, 61, 53, .72)",
            borderColor: colors.red,
            borderWidth: 1,
            borderRadius: 5
          }
        ]
      },
      options: baseOptions({
        indexAxis: "y",
        scales: { x: { beginAtZero: true, grid: { color: "#edf0f3" } } },
        plugins: {
          legend: { position: "bottom" },
          tooltip: {
            padding: 10,
            callbacks: {
              afterBody(items) {
                const row = rows[items[0].dataIndex];
                return `转化率: ${(Number(row.rate || 0)).toFixed(2)}%`;
              }
            }
          }
        }
      })
    });
  }

  function renderEvents() {
    const rows = (data.events || []).slice(0, 10);
    const canvas = toggleEmpty("analyticsEventChart", "analyticsEventEmpty", rows, ["events"]);
    if (!canvas) return;
    new Chart(canvas, {
      type: "doughnut",
      data: {
        labels: labels(rows),
        datasets: [{
          data: rows.map((row) => value(row, "events")),
          backgroundColor: [
            colors.red, colors.blue, colors.green, colors.amber, colors.violet,
            colors.cyan, "#475569", "#f97316", "#14b8a6", "#a855f7"
          ],
          borderColor: "#fff",
          borderWidth: 2
        }]
      },
      options: baseOptions({
        cutout: "58%",
        plugins: {
          legend: { position: "right" },
          tooltip: { padding: 10 }
        }
      })
    });
  }

  function renderSources() {
    const rows = (data.sources || []).slice(0, 10);
    const canvas = toggleEmpty("analyticsSourceChart", "analyticsSourceEmpty", rows, ["aiRuns", "revenueCents"]);
    if (!canvas) return;
    new Chart(canvas, {
      type: "bar",
      data: {
        labels: labels(rows),
        datasets: [
          {
            label: "AI 运行",
            data: rows.map((row) => value(row, "aiRuns")),
            backgroundColor: "rgba(15, 118, 110, .7)",
            borderColor: colors.green,
            borderWidth: 1,
            borderRadius: 5,
            yAxisID: "count"
          },
          {
            label: "收入",
            data: rows.map((row) => value(row, "revenueCents")),
            backgroundColor: "rgba(226, 61, 53, .24)",
            borderColor: colors.red,
            borderWidth: 1,
            borderRadius: 5,
            yAxisID: "money"
          }
        ]
      },
      options: baseOptions({
        scales: {
          count: { beginAtZero: true, grid: { color: "#edf0f3" } },
          money: {
            beginAtZero: true,
            position: "right",
            grid: { drawOnChartArea: false },
            ticks: { callback: yuan }
          }
        },
        plugins: {
          legend: { position: "bottom" },
          tooltip: {
            padding: 10,
            callbacks: {
              label(context) {
                const label = context.dataset.label || "";
                return label === "收入"
                  ? `${label}: ${yuan(context.parsed.y)}`
                  : `${label}: ${context.parsed.y}`;
              }
            }
          }
        }
      })
    });
  }

  function renderTools() {
    const rows = data.tools || [];
    const canvas = toggleEmpty("analyticsToolChart", "analyticsToolEmpty", rows, ["estimatedRevenueCents", "runs", "shareOpens"]);
    if (!canvas) return;
    new Chart(canvas, {
      type: "bar",
      data: {
        labels: labels(rows),
        datasets: [
          {
            label: "折算收入",
            data: rows.map((row) => value(row, "estimatedRevenueCents")),
            backgroundColor: "rgba(226, 61, 53, .68)",
            borderColor: colors.red,
            borderWidth: 1,
            borderRadius: 5,
            xAxisID: "money"
          },
          {
            label: "运行次数",
            data: rows.map((row) => value(row, "runs")),
            backgroundColor: "rgba(37, 99, 235, .22)",
            borderColor: colors.blue,
            borderWidth: 1,
            borderRadius: 5,
            xAxisID: "count"
          },
          {
            label: "分享访问",
            data: rows.map((row) => value(row, "shareOpens")),
            backgroundColor: "rgba(124, 58, 237, .24)",
            borderColor: colors.violet,
            borderWidth: 1,
            borderRadius: 5,
            xAxisID: "count"
          }
        ]
      },
      options: baseOptions({
        indexAxis: "y",
        scales: {
          money: { beginAtZero: true, ticks: { callback: yuan }, grid: { color: "#edf0f3" } },
          count: { beginAtZero: true, position: "top", grid: { drawOnChartArea: false } }
        },
        plugins: {
          legend: { position: "bottom" },
          tooltip: {
            padding: 10,
            callbacks: {
              label(context) {
                const label = context.dataset.label || "";
                return label === "折算收入"
                  ? `${label}: ${yuan(context.parsed.x)}`
                  : `${label}: ${context.parsed.x}`;
              }
            }
          }
        }
      })
    });
  }

  function renderCreatorWorks() {
    const rows = data.creatorWorks || [];
    const canvas = toggleEmpty("analyticsCreatorWorkChart", "analyticsCreatorWorkEmpty", rows, ["grossRevenueCents", "profitCents", "creatorAmountCents"]);
    if (!canvas) return;
    new Chart(canvas, {
      type: "bar",
      data: {
        labels: labels(rows),
        datasets: [
          {
            label: "折算收入",
            data: rows.map((row) => value(row, "grossRevenueCents")),
            backgroundColor: "rgba(37, 99, 235, .24)",
            borderColor: colors.blue,
            borderWidth: 1,
            borderRadius: 5
          },
          {
            label: "利润",
            data: rows.map((row) => value(row, "profitCents")),
            backgroundColor: "rgba(15, 118, 110, .64)",
            borderColor: colors.green,
            borderWidth: 1,
            borderRadius: 5
          },
          {
            label: "创作者分成",
            data: rows.map((row) => value(row, "creatorAmountCents")),
            backgroundColor: "rgba(217, 119, 6, .62)",
            borderColor: colors.amber,
            borderWidth: 1,
            borderRadius: 5
          }
        ]
      },
      options: baseOptions({
        scales: {
          y: { beginAtZero: true, ticks: { callback: yuan }, grid: { color: "#edf0f3" } },
          x: { ticks: { maxRotation: 30, minRotation: 0 } }
        },
        plugins: {
          legend: { position: "bottom" },
          tooltip: {
            padding: 10,
            callbacks: {
              label(context) {
                return `${context.dataset.label || ""}: ${yuan(context.parsed.y)}`;
              }
            }
          }
        }
      })
    });
  }

  renderTrend();
  renderFunnel();
  renderEvents();
  renderSources();
  renderTools();
  renderCreatorWorks();
})();
