-- Written by Ribbon (https://github.com/Schmiddisen/ribbon-launcher).
-- Saves where each chapter starts next to a book's progress, so that your own server can tell which
-- chapters or articles you have read. Ribbon writes this file only if your server asks for progress.

local ReaderUI = require("apps/reader/readerui")
local MOST = 300

local function chapters(ui)
    ui.toc:fillToc()
    local out = {}
    for _, entry in ipairs(ui.toc.toc) do
        if entry.depth == 1 and entry.page and #out < MOST then
            table.insert(out, { title = entry.title, page = entry.page })
        end
    end
    return out
end

local original = ReaderUI.saveSettings
function ReaderUI:saveSettings(...)
    local ok, found = pcall(chapters, self)
    if ok and self.doc_settings then self.doc_settings:saveSetting("ribbon_chapters", found) end
    return original(self, ...)
end
