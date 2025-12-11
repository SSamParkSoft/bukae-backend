package com.java.bukae.product.service;

import io.github.bonigarcia.wdm.WebDriverManager;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.select.Elements;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.PageLoadStrategy;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.springframework.stereotype.Service;

import java.io.File;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Slf4j
@Service
public class CoupangScraper {

    @PostConstruct
    public void initDriver() {
        // [수정] 리눅스(Docker) 환경이 아닐 때만 WebDriverManager 사용
        // Alpine에서는 apk로 설치한 드라이버를 쓰기 때문입니다.
        String os = System.getProperty("os.name").toLowerCase();
        if (!os.contains("linux")) {
            log.info("로컬 환경 감지: WebDriverManager 설정");
            WebDriverManager.chromedriver().setup();
        } else {
            log.info("리눅스(Docker) 환경 감지: 시스템에 설치된 Driver 사용");
        }
    }

    public List<String> scrapeDetailImages(String productUrl) {
        Set<String> uniqueImageUrls = new HashSet<>();
        WebDriver driver = null;

        try {
            ChromeOptions options = createChromeOptions();
            driver = new ChromeDriver(options);

            // ... (기존 로직 동일) ...
            driver.manage().timeouts().pageLoadTimeout(Duration.ofSeconds(30));
            driver.get(productUrl);

            // ... (스크롤 및 파싱 로직 동일) ...
            WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(10));
            wait.until(ExpectedConditions.presenceOfElementLocated(By.className("product-detail-content-border")));
            performSmartScroll(driver);

            String pageSource = driver.getPageSource();
            if (pageSource == null) return new ArrayList<>();

            Document doc = Jsoup.parse(pageSource);
            Elements images = doc.select("#productDetail img, .product-detail-content-border img, .vendor-inventory img");

            for (var img : images) {
                String src = extractImageUrl(img);
                if (isValidImageUrl(src)) uniqueImageUrls.add(src);
            }
        } catch (Exception e) {
            log.error("크롤링 오류: {}", e.getMessage());
        } finally {
            if (driver != null) {
                try { driver.quit(); } catch (Exception e) {}
            }
        }
        return new ArrayList<>(uniqueImageUrls);
    }

    private ChromeOptions createChromeOptions() {
        ChromeOptions options = new ChromeOptions();
        options.addArguments("--headless=new");
        options.addArguments("--no-sandbox");
        options.addArguments("--disable-dev-shm-usage");
        options.addArguments("--disable-gpu");
        options.addArguments("--window-size=1920,1080");
        options.addArguments("--disable-extensions");
        options.addArguments("--disable-popup-blocking");
        options.setPageLoadStrategy(PageLoadStrategy.NORMAL);
        options.addArguments("user-agent=Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36");
        options.addArguments("--disable-blink-features=AutomationControlled");

        // [중요] Docker(Alpine) 환경에서 Chromium 바이너리 위치 지정
        if (new File("/usr/bin/chromium").exists()) {
            options.setBinary("/usr/bin/chromium");
        } else if (new File("/usr/bin/chromium-browser").exists()) {
            options.setBinary("/usr/bin/chromium-browser");
        }

        return options;
    }

    /**
     * Lazy Loading 이미지를 로딩하기 위해 적절히 스크롤합니다.
     */
    private void performSmartScroll(WebDriver driver) {
        JavascriptExecutor js = (JavascriptExecutor) driver;

        try {
            // 상세 설명 시작 위치 근처로 이동
            js.executeScript("window.scrollTo(0, 500);");

            // 조금씩 내리면서 이미지 로딩 유도 (총 4~5회 정도면 대부분 커버됨)
            for (int i = 0; i < 4; i++) {
                js.executeScript("window.scrollBy(0, 1500);"); // 1500px씩 아래로
                Thread.sleep(500); // 0.5초 대기 (로딩 시간)
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("스크롤 중 인터럽트 발생");
        }
    }

    /**
     * img 태그에서 실제 URL 추출 (data-src 처리)
     */
    private String extractImageUrl(org.jsoup.nodes.Element img) {
        String src = img.attr("src");
        if (img.hasAttr("data-src") && !img.attr("data-src").isEmpty()) {
            src = img.attr("data-src");
        }
        if (src.startsWith("//")) {
            src = "https:" + src;
        }
        return src;
    }

    /**
     * 이미지 URL 유효성 검사 (아이콘, 투명 이미지 등 제외)
     */
    private boolean isValidImageUrl(String url) {
        if (url == null || url.isBlank()) return false;
        if (!url.startsWith("http")) return false;

        // 불필요한 이미지 필터링
        if (url.contains("blank.gif")) return false;
        if (url.contains("loading")) return false;
        if (url.contains("thumbnail")) return false; // 썸네일 제외 (상세 이미지만)

        // 확장자 체크 (옵션)
        String lower = url.toLowerCase();
        return lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") || lower.endsWith(".gif");
    }
}