package com.ruoyi.file.support.tools;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.qrcode.QRCodeWriter;
import com.nlf.calendar.Solar;
import com.nlf.calendar.util.HolidayUtil;
import com.ruoyi.file.domain.vo.ToolResult;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Map;
import javax.imageio.ImageIO;
import org.jsoup.Jsoup;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;

@Component
public class QueryTools
{
    private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789@#%&*+-!";
    private static final SecureRandom RANDOM = new SecureRandom();
    private final ObjectMapper mapper;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL).build();

    public QueryTools(ObjectMapper mapper)
    {
        this.mapper = mapper;
    }

    public ToolResult run(ToolJob job) throws Exception
    {
        return switch (job.action())
        {
            case "query.month" -> month(job.integer("year", 0, 1900, 2100), job.integer("month", 0, 1, 12));
            case "query.calendar" -> ToolJob.text(calendar(LocalDate.parse(job.required("date"))));
            case "query.qr" -> qr(job);
            case "query.password" -> ToolJob.text(password(job.integer("length", 18, 8, 128)));
            case "query.cron" -> ToolJob.text(cron(job.required("text")));
            case "query.fx" -> ToolJob.text(exchange(job, fetch("https://api.frankfurter.dev/v1/latest?base=CNY")));
            case "query.oil" -> ToolJob.text(oil(job.required("province"), fetch("https://www.autohome.com.cn/oil/")));
            default -> throw new IllegalArgumentException("未知查询");
        };
    }

    private ToolResult month(int year, int month)
    {
        int count = YearMonth.of(year, month).lengthOfMonth();
        var days = new ArrayList<String>(count);
        for (int i = 1; i <= count; i++)
        {
            var lunar = Solar.fromYmd(year, month, i).getLunar();
            var holiday = HolidayUtil.getHoliday(year, month, i);
            String label = lunar.getJieQi().isEmpty() ? lunar.getDayInChinese() : lunar.getJieQi();
            if (holiday != null) label = holiday.isWork() ? "调班" : holiday.getName();
            days.add(label);
        }
        return new ToolResult(days, null, null, null, null, null);
    }

    private String calendar(LocalDate date)
    {
        var lunar = Solar.fromYmd(date.getYear(), date.getMonthValue(), date.getDayOfMonth()).getLunar();
        return lunar + "  " + lunar.getJieQi() + "\n" + lunar.getYearInGanZhi() + "年 "
                + lunar.getMonthInGanZhi() + "月 " + lunar.getDayInGanZhi() + "日\n\n宜   "
                + String.join("、", lunar.getDayYi()) + "\n\n忌   " + String.join("、", lunar.getDayJi())
                + "\n\n冲   " + lunar.getDayChongDesc() + "   煞" + lunar.getDaySha();
    }

    private ToolResult qr(ToolJob job) throws Exception
    {
        String text = job.required("text");
        if (text.getBytes(StandardCharsets.UTF_8).length > 1800)
            throw new IllegalArgumentException("内容过长，请精简后重试");
        var bits = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 720, 720,
                Map.of(EncodeHintType.CHARACTER_SET, "UTF-8"));
        var image = new BufferedImage(bits.getWidth(), bits.getHeight(), BufferedImage.TYPE_BYTE_BINARY);
        for (int y = 0; y < bits.getHeight(); y++)
            for (int x = 0; x < bits.getWidth(); x++)
                image.setRGB(x, y, bits.get(x, y) ? 0 : 0xffffff);
        Path path = job.folder().resolve("qr.png");
        ImageIO.write(image, "png", path.toFile());
        return ToolJob.output(path);
    }

    private String password(int length)
    {
        StringBuilder value = new StringBuilder(length);
        for (int i = 0; i < length; i++) value.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        return value.toString();
    }

    private String cron(String expression)
    {
        String input = expression.trim().replaceAll("\\s+", " ");
        if (input.split(" ").length == 5) input = "0 " + input;
        CronExpression cron = CronExpression.parse(input);
        LocalDateTime time = LocalDateTime.now();
        DateTimeFormatter format = DateTimeFormatter.ofPattern("yyyy-MM-dd  HH:mm:ss");
        var lines = new ArrayList<String>();
        for (int i = 0; i < 6; i++)
        {
            time = cron.next(time);
            if (time == null) throw new IllegalArgumentException("表达式没有下一次执行时间");
            lines.add(format.format(time));
        }
        return String.join("\n", lines);
    }

    private String fetch(String url) throws InterruptedException
    {
        var request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10)).GET().build();
        try
        {
            var response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() == 200) return response.body();
        }
        catch (IOException ex)
        {
            throw new IllegalArgumentException("查询服务连接失败，请稍后重试", ex);
        }
        throw new IllegalArgumentException("查询服务暂不可用");
    }

    String exchange(ToolJob job, String json) throws IOException
    {
        var data = mapper.readTree(json);
        var rates = data.path("rates");
        String from = job.required("from");
        String to = job.required("to");
        double source = "CNY".equals(from) ? 1 : rates.path(from).asDouble();
        double target = "CNY".equals(to) ? 1 : rates.path(to).asDouble();
        if (source <= 0 || target <= 0) throw new IllegalArgumentException("该币种暂无汇率");
        double amount = job.number("amount", 100, 0, 1e12);
        return String.format(Locale.ROOT, "%,.4f %s\n\nFrankfurter  ·  %s 参考汇率",
                amount / source * target, to, data.path("date").asText());
    }

    String oil(String province, String html)
    {
        for (var row : Jsoup.parse(html).select("tr"))
        {
            var cells = row.select("td").eachText();
            if (cells.size() >= 5 && province.equals(cells.get(0)))
                return province + "  ·  元/升\n\n92# 汽油    " + cells.get(1) + "\n95# 汽油    " + cells.get(2)
                        + "\n98# 汽油    " + cells.get(3) + "\n0# 柴油      " + cells.get(4) + "\n\n来源  汽车之家今日油价表";
        }
        throw new IllegalArgumentException("未查询到该地区的价格");
    }
}
