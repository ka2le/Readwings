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
    private File copies;
    private volatile String fault = "";
    private static final String[] COLUMNS = {
        DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_FLAGS
    };
    @Override public boolean onCreate() {
        folder = new File(getContext().getFilesDir(), "fixtures");
        folder.mkdirs();
        copies = new File(getContext().getFilesDir(), "copy-fixtures"); copies.mkdirs();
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
        if (id.equals("copies-root")) return new Object[]{id,"Copies",DocumentsContract.Document.MIME_TYPE_DIR,0L,0L,0};
        if (id.startsWith("copy:")) { File f = new File(copies, id.substring(5)); return new Object[]{id,f.getName(),f.isDirectory() ? DocumentsContract.Document.MIME_TYPE_DIR : "application/epub+zip",f.lastModified(),f.length(),0}; }
        if (id.equals("root") || id.equals("nested")) return new Object[]{id,id.equals("root") ? "Reader checks" : "Nested books",DocumentsContract.Document.MIME_TYPE_DIR,0L,0L,0};
        File file = new File(folder,id);
        return new Object[]{id,id,id.endsWith(".pdf") ? "application/pdf" : id.endsWith(".epub") ? "application/epub+zip" : "text/plain",file.lastModified(),file.length(),0};
    }
    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        String id = DocumentsContract.getDocumentId(uri);
        MatrixCursor cursor = new MatrixCursor(COLUMNS);
        if ("children".equals(uri.getLastPathSegment())) {
            if (id.equals("copies-root") && fault.equals("loading")) {
                android.os.Bundle status = new android.os.Bundle();
                status.putBoolean(DocumentsContract.EXTRA_LOADING, true);
                cursor.setExtras(status);
                return cursor;
            }
            if (id.startsWith("copy:") && fault.equals("nested-error")) {
                android.os.Bundle status = new android.os.Bundle();
                status.putString(DocumentsContract.EXTRA_ERROR, "Fixture unavailable");
                cursor.setExtras(status);
                return cursor;
            }
            if (id.equals("root")) { cursor.addRow(row("nested")); cursor.addRow(row("Field Notes.pdf")); cursor.addRow(row("ignored.txt")); cursor.addRow(row("Broken.epub")); }
            if (id.equals("copies-root") || id.startsWith("copy:")) {
                File dir = id.equals("copies-root") ? copies : new File(copies, id.substring(5));
                File[] children = dir.listFiles();
                if (children != null) for (File f : children) cursor.addRow(row("copy:" + copies.toPath().relativize(f.toPath()).toString().replace('\\','/')));
            }
            if (id.equals("nested")) { cursor.addRow(row("The Quiet Hours.epub")); cursor.addRow(row("A Long Title About Finding Your Way Back to a Book.epub")); }
        } else {
            Object[] document = row(id);
            if (fault.equals("descriptor") || fault.equals("pipe")) document[4] = null;
            cursor.addRow(document);
        }
        return cursor;
    }
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode) throws java.io.FileNotFoundException {
        String id = DocumentsContract.getDocumentId(uri);
        File f = id.startsWith("copy:") ? new File(copies, id.substring(5)) : new File(folder,id);
        if (fault.equals("pipe") && mode.equals("r") && (id.equals("The Quiet Hours.epub") || id.startsWith("copy:"))) {
            return openPipeHelper(uri, "application/epub+zip", null, f, (pipe, source, type, options, file) -> {
                try (java.io.FileInputStream in = new java.io.FileInputStream(file);
                     FileOutputStream out = new FileOutputStream(pipe.getFileDescriptor())) {
                    byte[] buffer = new byte[4096];
                    for (int n; (n = in.read(buffer)) != -1;) out.write(buffer, 0, n);
                } catch (IOException ignored) { /* A rejected move closes the probe without reading. */ }
            });
        }
        if (fault.equals("short-read") && id.startsWith("copy:") && !id.contains("/") && mode.equals("r"))
            f = new File(folder, "Broken.epub"); // Return only three bytes, keeping the source metadata intact.
        return ParcelFileDescriptor.open(f, mode.contains("w") ? ParcelFileDescriptor.MODE_READ_WRITE | ParcelFileDescriptor.MODE_TRUNCATE : ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public android.os.Bundle call(String method, String arg, android.os.Bundle extras) {
        if ("fixtureFault".equals(method)) {
            fault = arg == null ? "" : arg;
            return new android.os.Bundle();
        }
        Uri uri = extras == null ? null : (Uri)extras.getParcelable("uri");
        if ("android:createDocument".equals(method) && uri != null && ("copies-root".equals(DocumentsContract.getDocumentId(uri)) || DocumentsContract.getDocumentId(uri).startsWith("copy:"))) {
            String name = extras.getString(DocumentsContract.Document.COLUMN_DISPLAY_NAME);
            if (name == null || name.contains("/") || name.contains("\\")) throw new IllegalArgumentException();
            String parentId = DocumentsContract.getDocumentId(uri);
            File parent = parentId.equals("copies-root") ? copies : new File(copies,parentId.substring(5));
            File f = new File(parent, name); int suffix = 1;
            while (f.exists()) f = new File(parent, (suffix++) + "-" + name);
            try { if (DocumentsContract.Document.MIME_TYPE_DIR.equals(extras.getString(DocumentsContract.Document.COLUMN_MIME_TYPE))) f.mkdir(); else f.createNewFile(); } catch (IOException e) { throw new IllegalStateException(e); }
            android.os.Bundle result = new android.os.Bundle();
            result.putParcelable("uri", DocumentsContract.buildDocumentUriUsingTree(uri, "copy:" + copies.toPath().relativize(f.toPath()).toString().replace('\\','/'))); return result;
        }
        if ("android:deleteDocument".equals(method) && uri != null) {
            String id = DocumentsContract.getDocumentId(uri);
            if (!id.startsWith("copy:") || id.contains("..")) throw new IllegalArgumentException();
            new File(copies, id.substring(5)).delete(); return new android.os.Bundle();
        }
        return super.call(method, arg, extras);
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
            StringBuilder links = new StringBuilder(), points = new StringBuilder();
            for (int i=0; i<chapters; i++) {
                links.append("<li><a href='chapter"+i+".xhtml'>Chapter "+(i+1)+"</a></li>");
                points.append("<navPoint id='n"+i+"'><navLabel><text>Chapter "+(i+1)+"</text></navLabel><content src='chapter"+i+".xhtml'/></navPoint>");
            }
            if (chapters == 3) {
                manifest.append("<item id='nav' href='nav.xhtml' media-type='application/xhtml+xml' properties='nav'/>");
                entry(zip,"OEBPS/nav.xhtml","<html xmlns='http://www.w3.org/1999/xhtml' xmlns:epub='http://www.idpf.org/2007/ops'><body><nav epub:type='toc'><ol>"+links+"</ol></nav></body></html>");
            } else {
                manifest.append("<item id='ncx' href='toc.ncx' media-type='application/x-dtbncx+xml'/>");
                entry(zip,"OEBPS/toc.ncx","<ncx xmlns='http://www.daisy.org/z3986/2005/ncx/'><navMap>"+points+"</navMap></ncx>");
            }
            String seriesMetadata = chapters == 3
                ? "<meta name='calibre:series' content='Embedded series'/><meta name='calibre:series_index' content='1.5'/>"
                : "<meta property='belongs-to-collection' id='series'>Embedded collection</meta><meta refines='#series' property='collection-type'>series</meta><meta refines='#series' property='group-position'>3</meta>";
            entry(zip,"OEBPS/book.opf","<package xmlns='http://www.idpf.org/2007/opf' version='3.0' unique-identifier='id'><metadata xmlns:dc='http://purl.org/dc/elements/1.1/'><dc:title>"+title+"</dc:title><dc:creator>Alex Rowan</dc:creator><dc:subject>Speculative fiction</dc:subject><dc:identifier id='id'>leaf-check</dc:identifier>"+seriesMetadata+"</metadata><manifest>"+manifest+"</manifest><spine>"+spine+"</spine></package>");
            for (int i=0; i<chapters; i++) {
                StringBuilder paragraphs = new StringBuilder();
                for (int p=0; p<71+i*11; p++) paragraphs.append("<p>Passage "+p+". The room was quiet, and the last of the afternoon light rested on the open book. There was no need to hurry. Each page held a little more of the world, a path that could be found again, even after a long time away. She turned the page and began to read.</p>");
                entry(zip,"OEBPS/chapter"+i+".xhtml","<!DOCTYPE html><html xmlns='http://www.w3.org/1999/xhtml'><head><title>"+title+"</title><style>body {font-family:serif;} p {margin:0 0 1em;} h1 {font-weight:normal;}</style><script>window.untrustedRan=true;</script></head><body><h1>"+title+"</h1>"+paragraphs+"</body></html>");
            }
        }
    }
}
