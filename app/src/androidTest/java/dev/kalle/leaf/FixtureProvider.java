package dev.kalle.leaf;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** A test-only provider with document-shaped URIs. Java keeps its standalone process dependency-free. */
public class FixtureProvider extends ContentProvider {
    private File folder;
    private static final String[] COLUMNS = {
        DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_FLAGS
    };
    @Override public boolean onCreate() {
        folder = new File(getContext().getFilesDir(), "fixtures");
        folder.mkdirs();
        try {
            epub(new File(folder, "The Quiet Hours.epub"), "The Quiet Hours", 3);
            epub(new File(folder, "A Long Title About Finding Your Way Back to a Book.epub"), "A Long Title About Finding Your Way Back to a Book", 2);
            try (FileOutputStream out = new FileOutputStream(new File(folder, "Broken.epub"))) { out.write(new byte[]{1,2,3}); }
            try (FileOutputStream out = new FileOutputStream(new File(folder, "ignored.txt"))) { out.write(new byte[]{1}); }
            PdfDocument pdf = new PdfDocument();
            for (int i=0; i<3; i++) {
                PdfDocument.Page page = pdf.startPage(new PdfDocument.PageInfo.Builder(420,600,i+1).create());
                page.getCanvas().drawColor(Color.WHITE);
                Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG); paint.setColor(Color.BLACK); paint.setTextSize(24);
                page.getCanvas().drawText("The Field Notes",32,60,paint); paint.setTextSize(14);
                page.getCanvas().drawText("Page " + (i+1),32,90,paint);
                for (int line=0; line<19; line++) page.getCanvas().drawText("A small observation, carefully kept.",32,140+line*20,paint);
                pdf.finishPage(page);
            }
            try (FileOutputStream out = new FileOutputStream(new File(folder,"Field Notes.pdf"))) { pdf.writeTo(out); }
            pdf.close();
            return true;
        } catch (IOException e) { throw new IllegalStateException(e); }
    }
    private Object[] row(String id) {
        if (id.equals("root") || id.equals("nested")) return new Object[]{id,id.equals("root") ? "Reader checks" : "Nested books",DocumentsContract.Document.MIME_TYPE_DIR,0L,0L,0};
        File file = new File(folder,id);
        return new Object[]{id,id,id.endsWith(".pdf") ? "application/pdf" : id.endsWith(".epub") ? "application/epub+zip" : "text/plain",file.lastModified(),file.length(),0};
    }
    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        String id = DocumentsContract.getDocumentId(uri);
        MatrixCursor cursor = new MatrixCursor(COLUMNS);
        if ("children".equals(uri.getLastPathSegment())) {
            if (id.equals("root")) { cursor.addRow(row("nested")); cursor.addRow(row("Field Notes.pdf")); cursor.addRow(row("ignored.txt")); cursor.addRow(row("Broken.epub")); }
            if (id.equals("nested")) { cursor.addRow(row("The Quiet Hours.epub")); cursor.addRow(row("A Long Title About Finding Your Way Back to a Book.epub")); }
        } else cursor.addRow(row(id));
        return cursor;
    }
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode) throws java.io.FileNotFoundException {
        return ParcelFileDescriptor.open(new File(folder,DocumentsContract.getDocumentId(uri)),ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public String getType(Uri uri) { return "application/octet-stream"; }
    @Override public Uri insert(Uri uri,ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri,ContentValues values,String selection,String[] args) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri,String selection,String[] args) { throw new UnsupportedOperationException(); }
    private void entry(ZipOutputStream zip,String name,String value) throws IOException {
        zip.putNextEntry(new ZipEntry(name)); zip.write(value.getBytes(StandardCharsets.UTF_8)); zip.closeEntry();
    }
    private void epub(File file,String title,int chapters) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(file))) {
            entry(zip,"mimetype","application/epub+zip");
            entry(zip,"META-INF/container.xml","<?xml version='1.0'?><container xmlns='urn:oasis:names:tc:opendocument:xmlns:container'><rootfiles><rootfile full-path='OEBPS/book.opf' media-type='application/oebps-package+xml'/></rootfiles></container>");
            StringBuilder manifest = new StringBuilder(), spine = new StringBuilder();
            for (int i=0; i<chapters; i++) { manifest.append("<item id='c"+i+"' href='chapter"+i+".xhtml' media-type='application/xhtml+xml'/>"); spine.append("<itemref idref='c"+i+"'/>"); }
            String seriesMetadata = chapters == 3
                ? "<meta name='calibre:series' content='Embedded series'/><meta name='calibre:series_index' content='1.5'/>"
                : "<meta property='belongs-to-collection' id='series'>Embedded collection</meta><meta refines='#series' property='collection-type'>series</meta><meta refines='#series' property='group-position'>3</meta>";
            entry(zip,"OEBPS/book.opf","<package xmlns='http://www.idpf.org/2007/opf' version='3.0' unique-identifier='id'><metadata xmlns:dc='http://purl.org/dc/elements/1.1/'><dc:title>"+title+"</dc:title><dc:creator>Alex Rowan</dc:creator><dc:subject>Speculative fiction</dc:subject><dc:identifier id='id'>leaf-check</dc:identifier>"+seriesMetadata+"</metadata><manifest>"+manifest+"</manifest><spine>"+spine+"</spine></package>");
            for (int i=0; i<chapters; i++) {
                StringBuilder paragraphs = new StringBuilder();
                for (int p=0; p<71; p++) paragraphs.append("<p>Passage "+p+". The room was quiet, and the last of the afternoon light rested on the open book. There was no need to hurry. Each page held a little more of the world, a path that could be found again, even after a long time away. She turned the page and began to read.</p>");
                entry(zip,"OEBPS/chapter"+i+".xhtml","<!DOCTYPE html><html xmlns='http://www.w3.org/1999/xhtml'><head><title>Section "+(i+1)+"</title><style>body {font-family:serif;} p {margin:0 0 1em;} h1 {font-weight:normal;}</style><script>window.untrustedRan=true;</script></head><body><h1>Chapter "+(i+1)+"</h1>"+paragraphs+"</body></html>");
            }
        }
    }
}
