-- Written by Ribbon (https://github.com/Schmiddisen/ribbon-launcher).
-- Holding a page button opens Ribbon's light panel or home screen; a short press still turns the page.
-- Change or turn this off in Ribbon's settings. Edits made here are overwritten.

-- Android key code -> what holding that key opens
local actions = {
    -- KEYS
}

local Device = require("device")
local Input = Device.input
local UIManager = require("ui/uimanager")

local HOLD = 0.5 -- seconds
local GAP = 0.7 -- longer than the pause before a held key starts to repeat

local original = Input.handleKeyBoardEv
local waiting -- key that is down and may still become a hold
local fired -- key whose hold has run
local last = 0 -- when that key was last reported down

local function open()
    fired, waiting = waiting, nil
    Device:openLink(actions[fired])
end

-- After a slow page the release may still be in the queue; let it be read before deciding.
local function hold()
    UIManager:scheduleIn(0.05, open)
end

local function forget()
    UIManager:unschedule(hold)
    UIManager:unschedule(open)
end

function Input:handleKeyBoardEv(ev)
    if not actions[ev.code] then return original(self, ev) end
    if ev.value ~= 0 then
        local now = ev.time.sec + ev.time.usec / 1000000
        -- Ribbon usually gets the release of a hold, so only a pause tells a new press from a repeat.
        local repeated = waiting == ev.code or fired == ev.code and now - last < GAP
        last = now
        if not repeated then
            forget()
            waiting, fired = ev.code, nil
            UIManager:scheduleIn(HOLD, hold)
        end
        return
    end
    if waiting ~= ev.code then
        fired = nil
        return
    end
    forget()
    waiting = nil
    local press = original(self, { type = ev.type, code = ev.code, value = 1, time = ev.time })
    UIManager:nextTick(function()
        local release = original(self, ev)
        if release then UIManager:handleInputEvent(release) end
    end)
    return press
end
