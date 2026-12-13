import { createAction } from "@reduxjs/toolkit";
import store from "../../store.js";

export const previousInputRecalledAction = createAction("previousInputRecalledAction");
export const recallPreviousInput = () => {
    store.dispatch(previousInputRecalledAction());
};

export const nextInputRecalledAction = createAction("nextInputRecalledAction");
export const recallNextInput = () => {
    store.dispatch(nextInputRecalledAction());
};
