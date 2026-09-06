(function () {
  "use strict";

  function initializeHomepageEditor() {
    var form = document.querySelector("[data-homepage-editor]");
    if (!form) {
      return;
    }

    var selects = Array.prototype.slice.call(form.querySelectorAll("[data-home-select]"));
    var validation = form.querySelector("[data-homepage-validation]");
    var submitButton = form.querySelector("button[type='submit']");

    function renderPreview(select) {
      var slotName = select.getAttribute("data-home-select");
      var preview = document.querySelector("[data-home-preview='" + slotName + "']");
      var option = select.options[select.selectedIndex];
      if (!preview || !option) {
        return;
      }

      var title = option.getAttribute("data-title") || "尚未配置";
      var author = option.getAttribute("data-author") || "请选择作品";
      var cover = option.getAttribute("data-cover") || "";
      var image = preview.querySelector("[data-preview-cover]");
      var placeholder = preview.querySelector(".homepage-image-placeholder");

      preview.querySelector("[data-preview-title]").textContent = title;
      preview.querySelector("[data-preview-author]").textContent = author;
      preview.classList.toggle("is-empty", !select.value);

      if (cover) {
        if (!image) {
          image = document.createElement("img");
          image.setAttribute("data-preview-cover", "");
          preview.insertBefore(image, preview.firstChild);
        }
        image.src = cover;
        image.alt = title + "封面";
        image.hidden = false;
        if (placeholder) {
          placeholder.hidden = true;
        }
      } else {
        if (image) {
          image.hidden = true;
        }
        if (placeholder) {
          placeholder.hidden = false;
        }
      }
    }

    function validateSelections() {
      var values = selects.map(function (select) { return select.value; }).filter(Boolean);
      var complete = values.length === selects.length;
      var unique = new Set(values).size === values.length;
      if (submitButton) {
        submitButton.disabled = !complete || !unique;
      }
      if (validation) {
        validation.textContent = !complete
          ? "请选择一个今日精选和四个推荐应用。"
          : (unique ? "当前编排有效，保存后立即生效。" : "精选和推荐不能选择同一个应用。");
        validation.classList.toggle("is-error", complete && !unique);
      }
    }

    selects.forEach(function (select) {
      select.addEventListener("change", function () {
        renderPreview(select);
        validateSelections();
      });
    });
    validateSelections();
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", initializeHomepageEditor);
  } else {
    initializeHomepageEditor();
  }
})();
