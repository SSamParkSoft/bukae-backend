document.documentElement.classList.add("js");

window.addEventListener("DOMContentLoaded", () => {
    requestAnimationFrame(() => {
        document.body.classList.add("is-ready");
    });

    document.querySelectorAll("a[href]").forEach((anchor) => {
        anchor.addEventListener("click", (event) => {
            const href = anchor.getAttribute("href");

            if (!href || href.startsWith("#") || anchor.target === "_blank" || anchor.hasAttribute("download")) {
                return;
            }

            const url = new URL(href, window.location.href);

            if (url.origin !== window.location.origin) {
                return;
            }

            if (event.metaKey || event.ctrlKey || event.shiftKey || event.altKey || event.button !== 0) {
                return;
            }

            event.preventDefault();
            document.body.classList.add("is-leaving");

            window.setTimeout(() => {
                window.location.href = url.href;
            }, 170);
        });
    });

    document.querySelectorAll("form[data-mock-flow]").forEach((form) => {
        form.addEventListener("submit", (event) => {
            event.preventDefault();
            document.body.classList.add("is-leaving");

            window.setTimeout(() => {
                window.location.href = form.getAttribute("action") || window.location.href;
            }, 170);
        });
    });
});
