package com.downloader.organization;

/** A matching rule can use extensions, a host suffix, or both. */
public record CategoryRule(String category, String extensions, String hostSuffix, String destination) { }
