package com.tonghui.erp.Common.utils;

import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;

/**
 * 带固定 Content-Type 的 MultipartFile 包装
 * <p>
 * 浏览器/命令行上传 docx 时可能给出 application/octet-stream，
 * 文件类型校验会误判；此处只覆盖 Content-Type，其余全部委托原文件。
 * </p>
 */
public class ContentTypeMultipartFile implements MultipartFile {

    private final MultipartFile delegate;
    private final String contentType;

    public ContentTypeMultipartFile(MultipartFile delegate, String contentType) {
        this.delegate = delegate;
        this.contentType = contentType;
    }

    @Override
    public String getName() {
        return delegate.getName();
    }

    @Override
    public String getOriginalFilename() {
        return delegate.getOriginalFilename();
    }

    @Override
    public String getContentType() {
        return contentType;
    }

    @Override
    public boolean isEmpty() {
        return delegate.isEmpty();
    }

    @Override
    public long getSize() {
        return delegate.getSize();
    }

    @Override
    public byte[] getBytes() throws IOException {
        return delegate.getBytes();
    }

    @Override
    public InputStream getInputStream() throws IOException {
        return delegate.getInputStream();
    }

    @Override
    public void transferTo(File dest) throws IOException, IllegalStateException {
        delegate.transferTo(dest);
    }
}
