package com.automationhub.playwright.service;

import com.automationhub.playwright.session.RunSession;
import com.microsoft.playwright.Page;
import org.springframework.stereotype.Service;

@Service
public class PageManager {

    public Page getActivePage(
            RunSession session) {

        return session.getPages()
                .get(session.getActivePageKey());
    }

    public void setActivePage(
            RunSession session,
            String pageKey) {

        session.setActivePageKey(pageKey);
    }

    public void addPage(
            RunSession session,
            String pageKey,
            Page page) {

        session.getPages()
                .put(pageKey, page);

        session.setActivePageKey(pageKey);
    }
}