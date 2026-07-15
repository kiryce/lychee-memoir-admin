(function () {
  "use strict";

  function initializeAdminShell() {
    var body = document.body;
    var sidebar = document.getElementById("admin-sidebar");
    var openButton = document.querySelector("[data-nav-open]");
    var closeButton = document.querySelector("[data-nav-close]");

    function setNavigationOpen(open) {
      body.classList.toggle("nav-open", open);
      if (openButton) {
        openButton.setAttribute("aria-expanded", String(open));
      }
      if (open && closeButton) {
        closeButton.focus();
      }
    }

    if (openButton && sidebar) {
      openButton.addEventListener("click", function () {
        setNavigationOpen(true);
      });
    }

    if (closeButton) {
      closeButton.addEventListener("click", function () {
        setNavigationOpen(false);
        if (openButton) {
          openButton.focus();
        }
      });
    }

    document.addEventListener("click", function (event) {
      if (!body.classList.contains("nav-open") || !sidebar || !openButton) {
        return;
      }
      if (!sidebar.contains(event.target) && !openButton.contains(event.target)) {
        setNavigationOpen(false);
      }
    });

    document.addEventListener("keydown", function (event) {
      if (event.key === "Escape" && body.classList.contains("nav-open")) {
        setNavigationOpen(false);
        if (openButton) {
          openButton.focus();
        }
      }
    });

    document.querySelectorAll(".nav a").forEach(function (link) {
      var linkUrl = new URL(link.href, window.location.origin);
      var currentPath = window.location.pathname;
      var linkPath = linkUrl.pathname;
      var isActive = currentPath === linkPath
        || (linkPath !== "/dashboard" && currentPath.indexOf(linkPath + "/") === 0);

      if (isActive) {
        link.classList.add("is-active");
        link.setAttribute("aria-current", "page");
      }

      link.addEventListener("click", function () {
        if (window.matchMedia("(max-width: 980px)").matches) {
          setNavigationOpen(false);
        }
      });
    });

    document.querySelectorAll("table").forEach(function (table) {
      if (table.parentElement && table.parentElement.classList.contains("table-scroll")) {
        return;
      }
      var wrapper = document.createElement("div");
      wrapper.className = "table-scroll";
      wrapper.tabIndex = 0;
      wrapper.setAttribute("role", "region");
      wrapper.setAttribute("aria-label", table.getAttribute("aria-label") || "数据表格，可横向滚动");
      table.parentNode.insertBefore(wrapper, table);
      wrapper.appendChild(table);
    });
  }

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", initializeAdminShell);
  } else {
    initializeAdminShell();
  }
})();
