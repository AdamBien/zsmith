import { configureStore } from "@reduxjs/toolkit";
import { consoleReducer } from "./console/entity/ConsoleReducer.js";
import { load } from "./console/control/TabStorage.js";

const reducer = { console: consoleReducer };
const kept = load();
const store = configureStore(kept ? { reducer, preloadedState: { console: kept } } : { reducer });
export default store;
