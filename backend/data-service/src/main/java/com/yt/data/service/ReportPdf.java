package com.yt.data.service;

import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import java.io.*;
import java.util.*;

@Service
public class ReportPdf {
    private final File fontFile;
    public ReportPdf(@Value("${REPORT_FONT_FILE:/run/fonts/report.ttf}") String fontFile) { this.fontFile=new File(fontFile); }

    public byte[] render(Map<String,Object> report) {
        if(!fontFile.isFile()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"报告中文字库未装载");
        try(PDDocument doc=new PDDocument(); ByteArrayOutputStream bytes=new ByteArrayOutputStream()) {
            PDType0Font font=PDType0Font.load(doc,fontFile);
            List<String> lines=new ArrayList<>();
            wrap(font,report.get("title").toString(),18,lines);
            int titleLines=lines.size();
            wrap(font,"版本 "+report.get("version")+"   编制 "+report.get("authorId")+"   审核 "+report.get("reviewerId"),11,lines);
            wrap(font,"发布时间 "+report.get("publishedAt")+"   岗位依据 "+report.get("publicationId"),11,lines);
            lines.add("");
            for(String paragraph:report.get("body").toString().split("\\R",-1)) wrap(font,paragraph,11,lines);
            for(int start=0;start<lines.size();start+=33) {
                PDPage page=new PDPage(PDRectangle.A4); doc.addPage(page);
                try(PDPageContentStream out=new PDPageContentStream(doc,page)) {
                    out.beginText(); out.newLineAtOffset(50,785); out.setLeading(21);
                    for(int i=start;i<Math.min(start+33,lines.size());i++) {
                        out.setFont(font,i<titleLines?18:11); out.showText(lines.get(i)); out.newLine();
                    }
                    out.endText();
                }
            }
            doc.getDocumentInformation().setTitle(report.get("title").toString());
            doc.save(bytes); return bytes.toByteArray();
        } catch(IllegalArgumentException e) { throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,"报告包含字库未覆盖的字符"); }
        catch(IOException e) { throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"报告生成失败",e); }
    }
    private void wrap(PDType0Font font,String input,int size,List<String> lines) throws IOException {
        StringBuilder line=new StringBuilder(); float width=0;
        for(int point:input.codePoints().toArray()) {
            String ch=Character.isISOControl(point)?" ":new String(Character.toChars(point));
            float advance=font.getStringWidth(ch)*size/1000;
            if(width+advance>490 && line.length()>0) { lines.add(line.toString()); line.setLength(0); width=0; }
            line.append(ch); width+=advance;
        }
        lines.add(line.toString());
    }
}
