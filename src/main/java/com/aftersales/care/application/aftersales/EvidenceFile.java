package com.aftersales.care.application.aftersales;

/**
 * 用户有权下载的售后附件。
 *
 * @param suffix 已根据文件内容识别的扩展名
 * @param content 原始文件内容，下载时原样返回
 */
public record EvidenceFile(String suffix, byte[] content) {}
