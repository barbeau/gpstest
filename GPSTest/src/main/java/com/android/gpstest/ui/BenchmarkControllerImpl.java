/*
 * Copyright (C) 2018 Sean J. Barbeau
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.gpstest.ui;

import static android.text.TextUtils.isEmpty;
import static android.view.View.GONE;
import static android.view.View.INVISIBLE;
import static android.view.View.VISIBLE;

import android.animation.LayoutTransition;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.text.Editable;
import android.text.TextWatcher;
import androidx.appcompat.app.AlertDialog;
import android.os.Build;
import android.os.Build.VERSION;
import android.os.Build.VERSION_CODES;
import android.util.Log;
import android.util.Pair;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.FrameLayout.LayoutParams;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.constraintlayout.motion.widget.MotionLayout;
import androidx.constraintlayout.motion.widget.MotionLayout.TransitionListener;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.Observer;
import androidx.lifecycle.ViewModelProviders;

import com.android.gpstest.Application;
import com.android.gpstest.R;
import com.android.gpstest.chart.DistanceValueFormatter;
import com.android.gpstest.library.model.AvgError;
import com.android.gpstest.library.model.MeasuredError;
import com.android.gpstest.library.util.IOUtils;
import com.android.gpstest.library.util.LibUIUtils;
import com.android.gpstest.library.util.MathUtils;
import com.android.gpstest.library.util.PreferenceUtils;
import com.android.gpstest.util.UIUtils;
import com.github.mikephil.charting.charts.LineChart;
import com.github.mikephil.charting.components.Legend;
import com.github.mikephil.charting.components.XAxis;
import com.github.mikephil.charting.components.XAxis.XAxisPosition;
import com.github.mikephil.charting.components.YAxis;
import com.github.mikephil.charting.components.YAxis.AxisDependency;
import com.github.mikephil.charting.data.Entry;
import com.github.mikephil.charting.data.LineData;
import com.github.mikephil.charting.data.LineDataSet;
import com.github.mikephil.charting.interfaces.datasets.ILineDataSet;
import com.github.mikephil.charting.utils.ColorTemplate;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.textfield.TextInputLayout;
import com.sothree.slidinguppanel.SlidingUpPanelLayout;
import com.sothree.slidinguppanel.SlidingUpPanelLayout.PanelSlideListener;
import com.sothree.slidinguppanel.SlidingUpPanelLayout.PanelState;

/**
 * This class encapsulates logic used for the benchmarking feature that compares a user-entered
 * ground truth value against the GPS location.
 */
public class BenchmarkControllerImpl implements BenchmarkController {

    private static final String TAG = "BenchmarkCntlrImpl";

    private static final String GROUND_TRUTH_LAT = "ground_truth_card_lat";

    private static final String GROUND_TRUTH_LONG = "ground_truth_card_long";

    private static final String GROUND_TRUTH_ALT = "ground_truth_card_alt";

    private static final int ERROR_SET = 0;

    private static final int ESTIMATED_ACCURACY_SET = 1;

    private static final float UNIT_VERT_BIAS_HOR_ERROR_ONLY = 0.582f;

    private static final float UNIT_VERT_BIAS_INCL_VERT_ERROR = 0.25f;

    MaterialCardView mGroundTruthCardView, mVerticalErrorCardView;
    View mBenchmarkTopSheet;
    View mBenchmarkCardContainer;
    View mTopSheetHandle;
    TextView mTopSheetHandleIcon;
    boolean mIsTopSheetTucked = false;

    MotionLayout mMotionLayout;

    TextView mErrorView, mVertErrorView, mAvgErrorView, mAvgVertErrorView, mErrorLabel, mAvgErrorLabel, mLeftDivider, mRightDivider, mErrorUnit, mAvgErrorUnit;
    TextInputLayout mLatText, mLongText, mAltText;
    Button mSaveGroundTruth;
    MaterialButton mClearGroundTruth;
    MaterialButton mQrCode;

    SlidingUpPanelLayout mSlidingPanel;

    PanelState mLastPanelState;

    ViewGroup mSlidingPanelHeader;

    LineChart mErrorChart, mVertErrorChart;

    int mChartTextColor;

    String mPrefDistanceUnits;

    private static final String METERS = Application.Companion.getApp().getResources().getStringArray(R.array.preferred_distance_units_values)[0];

    BenchmarkViewModel mViewModel;

    private final Observer<Boolean> mAllowGroundTruthEditObserver = new Observer<Boolean>() {
        @Override
        public void onChanged(@Nullable final Boolean allowEdit) {
            if (!allowEdit) {
                Location gt = mViewModel.getGroundTruthLocation().getValue();
                if (gt == null) {
                    return;
                }
                if (gt.hasAltitude()) {
                    // Set default text size and align units properly
                    mErrorView.setTextSize(TypedValue.COMPLEX_UNIT_PX, Application.Companion.getApp().getResources().getDimension(R.dimen.ground_truth_sliding_header_vert_text_size));
                    mAvgErrorView.setTextSize(TypedValue.COMPLEX_UNIT_PX, Application.Companion.getApp().getResources().getDimension(R.dimen.ground_truth_sliding_header_vert_text_size));
                    LibUIUtils.setVerticalBias(mErrorUnit, UNIT_VERT_BIAS_INCL_VERT_ERROR);
                    LibUIUtils.setVerticalBias(mAvgErrorUnit, UNIT_VERT_BIAS_INCL_VERT_ERROR);
                } else {
                    // No altitude provided - Hide vertical error chart card
                    mVerticalErrorCardView.setVisibility(GONE);
                    // Set default text size and align units properly
                    mErrorView.setTextSize(TypedValue.COMPLEX_UNIT_PX, Application.Companion.getApp().getResources().getDimension(R.dimen.ground_truth_sliding_header_error_text_size));
                    mAvgErrorView.setTextSize(TypedValue.COMPLEX_UNIT_PX, Application.Companion.getApp().getResources().getDimension(R.dimen.ground_truth_sliding_header_error_text_size));
                    LibUIUtils.setVerticalBias(mErrorUnit, UNIT_VERT_BIAS_HOR_ERROR_ONLY);
                    LibUIUtils.setVerticalBias(mAvgErrorUnit, UNIT_VERT_BIAS_HOR_ERROR_ONLY);
                }

                // Collapse card and dynamically fit height cleanly below SAVE/EDIT button
                mMotionLayout.transitionToEnd();
                syncCardHeightToContent();

                // Show sliding panel if we're showing the Accuracy fragment and the sliding panel isn't visible
                if (mGroundTruthCardView.getVisibility() == VISIBLE && mSlidingPanel.getPanelState() == PanelState.HIDDEN) {
                    mSlidingPanel.setPanelState(PanelState.COLLAPSED);
                } else if (mGroundTruthCardView.getVisibility() == GONE) {
                    // A test was started using a saved ground truth, but the user started the app at another fragment other than Accuracy.  Set the last
                    // sliding panel state to COLLAPSED so it becomes visible when the user switches to the Accuracy fragment
                    mLastPanelState = PanelState.COLLAPSED;
                }
            } else {
                // Edits are allowed - expand card and fit height cleanly below SAVE button
                setTopSheetTucked(false, true);
                mMotionLayout.transitionToStart();
                syncCardHeightToContent();

                // Collapse sliding panel if it's anchored so there is room
                if (mSlidingPanel.getPanelState() == PanelState.ANCHORED) {
                    mSlidingPanel.setPanelState(PanelState.COLLAPSED);
                }
            }
        }
    };

    private final Observer<Pair<Location, MeasuredError>> mLocationErrorPairObserver = new Observer<Pair<Location, MeasuredError>>() {
        @Override
        public void onChanged(@Nullable final Pair<Location, MeasuredError> locationErrorPair) {
            if (locationErrorPair == null || locationErrorPair.first == null || locationErrorPair.second == null) {
                return;
            }
            Location location = locationErrorPair.first;
            MeasuredError error = locationErrorPair.second;
            if (mErrorView != null) {
                mErrorUnit.setVisibility(VISIBLE);
                mErrorView.setVisibility(VISIBLE);
                if (mPrefDistanceUnits.equalsIgnoreCase(METERS)) {
                    mErrorView.setText(Application.Companion.getApp().getString(R.string.benchmark_error, error.getError()));
                    mErrorUnit.setText(Application.Companion.getApp().getString(R.string.meters_abbreviation));
                } else {
                    // Feet
                    mErrorView.setText(Application.Companion.getApp().getString(R.string.benchmark_error, LibUIUtils.toFeet(error.getError())));
                    mErrorUnit.setText(Application.Companion.getApp().getString(R.string.feet_abbreviation));
                }
            }
            if (mVertErrorView != null && !Double.isNaN(error.getVertError())) {
                // Vertical errors
                mErrorLabel.setText(R.string.horizontal_vertical_error_label);
                mLeftDivider.setVisibility(VISIBLE);
                mRightDivider.setVisibility(VISIBLE);
                mVertErrorView.setVisibility(VISIBLE);
                if (mPrefDistanceUnits.equalsIgnoreCase(METERS)) {
                    mVertErrorView.setText(Application.Companion.getApp().getString(R.string.benchmark_error, Math.abs(error.getVertError())));
                } else {
                    // Feet
                    mVertErrorView.setText(Application.Companion.getApp().getString(R.string.benchmark_error, LibUIUtils.toFeet(Math.abs(error.getVertError()))));
                }
                mVerticalErrorCardView.setVisibility(VISIBLE);
            } else {
                // Hide any vertical error indication
                mErrorLabel.setText(R.string.horizontal_error_label);
                mLeftDivider.setVisibility(GONE);
                mRightDivider.setVisibility(GONE);
                mVertErrorView.setVisibility(GONE);
                mVerticalErrorCardView.setVisibility(GONE);
            }
            addErrorToGraphs(mViewModel.getAvgError().getValue().getCount(), error, location);
        }
    };

    private final Observer<AvgError> mAvgErrorObserver = new Observer<AvgError>() {
        @Override
        public void onChanged(@Nullable final AvgError avgError) {
            if (mAvgErrorView != null) {
                mAvgErrorUnit.setVisibility(VISIBLE);
                mAvgErrorView.setVisibility(VISIBLE);
                if (mPrefDistanceUnits.equalsIgnoreCase(METERS)) {
                    mAvgErrorView.setText(Application.Companion.getApp().getString(R.string.benchmark_error, avgError.getAvgError()));
                    mAvgErrorUnit.setText(Application.Companion.getApp().getString(R.string.meters_abbreviation));
                } else {
                    // Feet
                    mAvgErrorView.setText(Application.Companion.getApp().getString(R.string.benchmark_error, LibUIUtils.toFeet(avgError.getAvgError())));
                    mAvgErrorUnit.setText(Application.Companion.getApp().getString(R.string.feet_abbreviation));
                }
                mAvgErrorLabel.setText(Application.Companion.getApp().getString(R.string.avg_error_label, avgError.getCount()));
            }
            if (mAvgVertErrorView != null && !Double.isNaN(avgError.getAvgVertAbsError())) {
                // Vertical errors
                mAvgVertErrorView.setVisibility(VISIBLE);
                if (mPrefDistanceUnits.equalsIgnoreCase(METERS)) {
                    mAvgVertErrorView.setText(Application.Companion.getApp().getString(R.string.benchmark_error, avgError.getAvgVertAbsError()));
                } else {
                    mAvgVertErrorView.setText(Application.Companion.getApp().getString(R.string.benchmark_error, LibUIUtils.toFeet(avgError.getAvgVertAbsError())));
                }
            } else {
                // Hide any vertical error indication
                mAvgVertErrorView.setVisibility(GONE);
            }
        }
    };

    public BenchmarkControllerImpl(AppCompatActivity activity, View v) {
        if (Application.Companion.getPrefs().getBoolean(activity.getString(R.string.pref_key_dark_theme), false)) {
            // Dark theme
            mChartTextColor = ContextCompat.getColor(activity, R.color.body_text_1_dark);
        } else {
            // Light theme
            mChartTextColor = ContextCompat.getColor(activity, R.color.body_text_1_light);
        }
        mSlidingPanel = v.findViewById(R.id.bottom_sliding_layout);
        mSlidingPanelHeader = v.findViewById(R.id.sliding_panel_header);
        mErrorView = v.findViewById(R.id.error);
        mVertErrorView = v.findViewById(R.id.vert_error);
        mAvgErrorView = v.findViewById(R.id.avg_error);
        mAvgVertErrorView = v.findViewById(R.id.avg_vert_error);
        mErrorLabel = v.findViewById(R.id.error_label);
        mAvgErrorLabel = v.findViewById(R.id.avg_error_label);
        mAvgErrorLabel.setText(Application.Companion.getApp().getString(R.string.avg_error_label, 0));
        mLeftDivider = v.findViewById(R.id.divider_left);
        mRightDivider = v.findViewById(R.id.divider_right);
        mErrorUnit = v.findViewById(R.id.error_unit);
        mAvgErrorUnit = v.findViewById(R.id.avg_error_unit);
        mErrorChart = v.findViewById(R.id.error_chart);
        mVertErrorChart = v.findViewById(R.id.vert_error_chart);
        initChart(mErrorChart);
        initChart(mVertErrorChart);
        setupUnitPreferences();
        mVerticalErrorCardView = v.findViewById(R.id.vert_error_layout);
        mGroundTruthCardView = v.findViewById(R.id.benchmark_card);
        mBenchmarkTopSheet = v.findViewById(R.id.benchmark_top_sheet);
        mBenchmarkCardContainer = v.findViewById(R.id.benchmark_card_container);
        mTopSheetHandle = v.findViewById(R.id.benchmark_sheet_handle);
        mTopSheetHandleIcon = v.findViewById(R.id.benchmark_sheet_handle_icon);

        mGroundTruthCardView.getLayoutTransition()
                .enableTransitionType(LayoutTransition.CHANGING);

        mMotionLayout = v.findViewById(R.id.motion_layout);
        mSaveGroundTruth = v.findViewById(R.id.save);
        mClearGroundTruth = v.findViewById(R.id.clear);
        mQrCode = v.findViewById(R.id.qr_code);
        setupTopSheetToggle();
        mLatText = v.findViewById(R.id.ground_truth_lat);
        mLongText = v.findViewById(R.id.ground_truth_long);
        mAltText = v.findViewById(R.id.ground_truth_alt);
        mMotionLayout.setTransitionListener(new TransitionListener() {
            @Override
            public void onTransitionTrigger(MotionLayout motionLayout, int i, boolean b, float v) {
            }

            @Override
            public void onTransitionStarted(MotionLayout motionLayout, int i, int i1) {
            }

            @Override
            public void onTransitionChange(MotionLayout motionLayout, int startId, int endId, float progress) {
            }

            @Override
            public void onTransitionCompleted(MotionLayout motionLayout, int currentId) {
                if (currentId == R.id.expanded) {
                    onCardExpanded();
                } else {
                    onCardCollapsed();
                }
                syncCardHeightToContent();
            }
        });

        mSaveGroundTruth.setOnClickListener(view -> {
            if (!mViewModel.getBenchmarkCardCollapsed()) {
                if (!UIUtils.isValidLocationWithErrorDialog(activity, mLatText.getEditText().getText().toString(), mLongText.getEditText().getText().toString(), mAltText.getEditText().getText().toString())) {
                    return;
                }
                resetError();
                saveGroundTruth();
            } else {
                editGroundTruth();
            }
        });

        if (mClearGroundTruth != null) {
            mClearGroundTruth.setOnClickListener(view -> new AlertDialog.Builder(activity)
                    .setTitle(R.string.clear_ground_truth_title)
                    .setMessage(R.string.clear_ground_truth_message)
                    .setPositiveButton(R.string.clear, (dialog, which) -> clearGroundTruth())
                    .setNegativeButton(R.string.cancel, null)
                    .show());
        }
        TextWatcher clearButtonWatcher = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                updateClearButtonVisibility();
            }
        };
        if (mLatText.getEditText() != null) mLatText.getEditText().addTextChangedListener(clearButtonWatcher);
        if (mLongText.getEditText() != null) mLongText.getEditText().addTextChangedListener(clearButtonWatcher);
        if (mAltText.getEditText() != null) mAltText.getEditText().addTextChangedListener(clearButtonWatcher);
        updateClearButtonVisibility();

        mQrCode.setOnClickListener(view -> {
            if (!Application.Companion.getPrefs().getBoolean(
                    Application.Companion.getApp().getString(R.string.pref_key_never_show_qr_code_instructions), false)) {
                UIUtils.createQrCodeDialog(activity).show();
            } else {
                IOUtils.openQrCodeReader(activity);
            }
        });

        setupSlidingPanel();

        mViewModel = ViewModelProviders.of(activity).get(BenchmarkViewModel.class);
        mViewModel.getAllowGroundTruthEdit().observe(activity, mAllowGroundTruthEditObserver);
        mViewModel.getLocationErrorPair().observe(activity, mLocationErrorPairObserver);
        mViewModel.getAvgError().observe(activity, mAvgErrorObserver);
        if (isTestInProgress()) {
            // Test is already in progress (e.g., due to device rotation), restore model to views
            updateGroundTruthEditTexts(mViewModel.getGroundTruthLocation().getValue());
            saveGroundTruth();
            restoreGraphData();
            onCardCollapsed();
        } else {
            Location groundTruth;
            // If a SHOW_RADAR or geo: URI was passed via an Intent (e.g., from BenchMap or OsmAnd app), use that as ground truth
            if (!mViewModel.isLaunchIntentConsumed() && (IOUtils.isShowRadarIntent(Application.Companion.getApp(), activity.getIntent()) || IOUtils.isGeoIntent(Application.Companion.getApp(), activity.getIntent()))) {
                mViewModel.setLaunchIntentConsumed(true);
                groundTruth = IOUtils.getLocationFromIntent(Application.Companion.getApp(), activity.getIntent());
                if (IOUtils.isGeoIntent(Application.Companion.getApp(), activity.getIntent())) {
                    groundTruth.removeAltitude(); // TODO - RFC 5870 requires altitude height above geoid, which we can't support yet (see #296 and #530), so remove altitude here
                }
                if (groundTruth != null) {
                    Toast.makeText(activity, Application.Companion.getApp().getString(R.string.show_radar_valid_location), Toast.LENGTH_LONG).show();
                    restoreGroundTruth(groundTruth);
                } else {
                    Toast.makeText(activity, Application.Companion.getApp().getString(R.string.show_radar_invalid_location), Toast.LENGTH_LONG).show();
                }
            } else if (Application.Companion.getPrefs().contains(GROUND_TRUTH_LAT)) {
                // If there is a saved ground truth value from previous executions, start test using that
                groundTruth = new Location("ground_truth");
                groundTruth.setLatitude(PreferenceUtils.getDouble(GROUND_TRUTH_LAT, Double.NaN, Application.Companion.getPrefs()));
                groundTruth.setLongitude(PreferenceUtils.getDouble(GROUND_TRUTH_LONG, Double.NaN, Application.Companion.getPrefs()));
                if (Application.Companion.getPrefs().contains(GROUND_TRUTH_ALT)) {
                    groundTruth.setAltitude(PreferenceUtils.getDouble(GROUND_TRUTH_ALT, Double.NaN, Application.Companion.getPrefs()));
                }
                restoreGroundTruth(groundTruth);
            }
        }
    }

    /**
     * Initializes a test with a pre-existing ground truth location (e.g., from an Intent or preferences)
     *
     * @param location location to use as the ground truth location
     */
    private void restoreGroundTruth(Location location) {
        updateGroundTruthEditTexts(location);
        resetError();
        saveGroundTruth();
        onCardCollapsed();
    }

    /**
     * Should be called when the ground truth card state is fully expanded
     */
    private void onCardExpanded() {
        mSaveGroundTruth.setText(Application.Companion.getApp().getString(R.string.save));
        mLatText.setEnabled(true);
        mLongText.setEnabled(true);
        mAltText.setEnabled(true);
        mLatText.setFocusable(true);
        mLongText.setFocusable(true);
        mAltText.setFocusable(true);
        syncCardHeightToContent();
    }

    /**
     * Should be called when the ground truth card state is fully collapsed
     */
    private void onCardCollapsed() {
        mSaveGroundTruth.setText(Application.Companion.getApp().getString(R.string.edit));
        mLatText.setEnabled(false);
        mLongText.setEnabled(false);
        mAltText.setEnabled(false);
        mLatText.setFocusable(false);
        mLongText.setFocusable(false);
        mAltText.setFocusable(false);
        syncCardHeightToContent();
    }

    /**
     * Initialize the ground truth value from the values in the lat/long/alt text boxes
     */
    private void saveGroundTruth() {
        // Save Ground Truth
        Location groundTruthLocation = new Location("ground_truth");

        if (!isEmpty(mLatText.getEditText().getText().toString()) && !isEmpty(mLongText.getEditText().getText().toString())) {
            groundTruthLocation.setLatitude(MathUtils.toDouble(mLatText.getEditText().getText().toString()));
            groundTruthLocation.setLongitude(MathUtils.toDouble(mLongText.getEditText().getText().toString()));
        }
        if (!isEmpty(mAltText.getEditText().getText().toString())) {
            // Use altitude for measuring vertical error
            groundTruthLocation.setAltitude(MathUtils.toDouble(mAltText.getEditText().getText().toString()));
        }
        mViewModel.setGroundTruthLocation(groundTruthLocation);
        mViewModel.setBenchmarkCardCollapsed(true);
        mViewModel.setAllowGroundTruthEdit(false);

        PreferenceUtils.saveDouble(GROUND_TRUTH_LAT, groundTruthLocation.getLatitude(), Application.Companion.getPrefs());
        PreferenceUtils.saveDouble(GROUND_TRUTH_LONG, groundTruthLocation.getLongitude(), Application.Companion.getPrefs());
        if (groundTruthLocation.hasAltitude()) {
            PreferenceUtils.saveDouble(GROUND_TRUTH_ALT, groundTruthLocation.getAltitude(), Application.Companion.getPrefs());
        } else {
            PreferenceUtils.remove(GROUND_TRUTH_ALT, Application.Companion.getPrefs());
        }
        updateClearButtonVisibility();
    }

    /**
     * Clears saved ground truth location from preferences, map overlays, input fields, and error charts
     */
    private void clearGroundTruth() {
        PreferenceUtils.remove(GROUND_TRUTH_LAT, Application.Companion.getPrefs());
        PreferenceUtils.remove(GROUND_TRUTH_LONG, Application.Companion.getPrefs());
        PreferenceUtils.remove(GROUND_TRUTH_ALT, Application.Companion.getPrefs());

        if (mLatText.getEditText() != null) mLatText.getEditText().setText("");
        if (mLongText.getEditText() != null) mLongText.getEditText().setText("");
        if (mAltText.getEditText() != null) mAltText.getEditText().setText("");

        resetError();
        mViewModel.setGroundTruthLocation(null);
        mViewModel.setBenchmarkCardCollapsed(false);
        mViewModel.setAllowGroundTruthEdit(true);

        mLastPanelState = PanelState.HIDDEN;
        if (mSlidingPanel != null) {
            mSlidingPanel.setPanelState(PanelState.HIDDEN);
        }
        setTopSheetTucked(false, true);
        updateClearButtonVisibility();
        syncCardHeightToContent();
    }

    private void updateClearButtonVisibility() {
        if (mClearGroundTruth == null) {
            return;
        }
        boolean hasSaved = Application.Companion.getPrefs().contains(GROUND_TRUTH_LAT);
        boolean hasInput = (mLatText.getEditText() != null && !isEmpty(mLatText.getEditText().getText()))
                || (mLongText.getEditText() != null && !isEmpty(mLongText.getEditText().getText()))
                || (mAltText.getEditText() != null && !isEmpty(mAltText.getEditText().getText()));
        mClearGroundTruth.setVisibility((hasSaved || hasInput) ? VISIBLE : GONE);
    }

    /**
     * Expands the ground truth card to allow the user to enter a new ground truth value
     */
    private void editGroundTruth() {
        mViewModel.setBenchmarkCardCollapsed(false);
        mViewModel.setAllowGroundTruthEdit(true);
    }

    private void initChart(LineChart errorChart) {
        errorChart.getDescription().setEnabled(false);
        errorChart.setTouchEnabled(true);
        errorChart.setDragEnabled(true);
        errorChart.setScaleEnabled(true);
        errorChart.setDrawGridBackground(false);
        // If disabled, scaling can be done on x- and y-axis separately
        errorChart.setPinchZoom(true);

        // Set an alternate background color
        //mErrorChart.setBackgroundColor(Color.LTGRAY);

        LineData data = new LineData();
        //data.setValueTextColor(Color.WHITE);

        // Add empty data
        errorChart.setData(data);

        // Get the legend (only possible after setting data)
        Legend l = errorChart.getLegend();
        l.setEnabled(true);
        l.setTextColor(mChartTextColor);

//        // Modify the legend ...
//        l.setForm(Legend.LegendForm.LINE);
//        //l.setTypeface(tfLight);
//        l.setTextColor(Color.WHITE);

        XAxis xAxis = errorChart.getXAxis();
        //xAxis.setTypeface(tfLight);
        xAxis.setTextColor(mChartTextColor);
        xAxis.setDrawGridLines(false);
        xAxis.setAvoidFirstLastClipping(true);
        xAxis.setEnabled(true);
        xAxis.setPosition(XAxisPosition.BOTTOM);
        xAxis.setGranularity(1f);

        YAxis leftAxis = errorChart.getAxisLeft();
        //leftAxis.setTypeface(tfLight);
        leftAxis.setTextColor(mChartTextColor);
        leftAxis.setAxisMinimum(0f);
        leftAxis.setDrawGridLines(true);

        YAxis rightAxis = errorChart.getAxisRight();
        rightAxis.setEnabled(false);
    }

    private void initChartUnits(LineChart errorChart) {
        String unit;
        if (mPrefDistanceUnits.equalsIgnoreCase(METERS)) {
            unit = Application.Companion.getApp().getString(R.string.meters_abbreviation);
        } else {
            unit = Application.Companion.getApp().getString(R.string.feet_abbreviation);
        }

        DistanceValueFormatter formatter = new DistanceValueFormatter(unit);
        errorChart.getAxisLeft().setValueFormatter(formatter);
    }

    private void resetError() {
        mViewModel.reset();
        mErrorView.setVisibility(INVISIBLE);
        mVertErrorView.setVisibility(INVISIBLE);
        mAvgErrorView.setVisibility(INVISIBLE);
        mAvgVertErrorView.setVisibility(INVISIBLE);
        mLeftDivider.setVisibility(INVISIBLE);
        mRightDivider.setVisibility(INVISIBLE);
        mErrorUnit.setVisibility(INVISIBLE);
        mAvgErrorUnit.setVisibility(INVISIBLE);
        mAvgErrorLabel.setText(Application.Companion.getApp().getString(R.string.avg_error_label, 0));

        mErrorChart.clearValues();
        mVertErrorChart.clearValues();
    }

    /**
     * Load data from the view model into the graphs, for example after rotation
     */
    private void restoreGraphData() {
        mErrorChart.clearValues();
        mVertErrorChart.clearValues();
        int i = 1;
        for (Pair<Location, MeasuredError> pair : mViewModel.getLocationErrorPairs()) {
            addErrorToGraphs(i, pair.second, pair.first);
            i++;
        }
    }

    /**
     * Called from the hosting Activity when onBackPressed() is called (i.e., when the user
     * presses the back button)
     * @return true if the controller handled in the click and super.onBackPressed() should not be
     * called by the hosting Activity, or false if the controller didn't handle the click and
     * super.onBackPressed() should be called
     */
    @Override
    public boolean onBackPressed() {
        // Collapse the panel when the user presses the back button
        if (mSlidingPanel != null) {
            // Collapse the sliding panel if its anchored or expanded
            if (mSlidingPanel.getPanelState() == PanelState.EXPANDED
                    || mSlidingPanel.getPanelState() == PanelState.ANCHORED) {
                mSlidingPanel.setPanelState(PanelState.COLLAPSED);
                return true;
            }
        }
        return false;
    }

    private BackInterceptListener mBackInterceptListener;
    private boolean mIsBackIntercepting = false;

    /**
     * Returns true if the controller will handle the back button (e.g., if a sliding panel is open),
     * or false if it will not
     * @return true if the controller will handle the back button, or false if it will not
     */
    @Override
    public boolean isBackIntercepting() {
        return mIsBackIntercepting;
    }

    @Override
    public void setBackInterceptListener(BackInterceptListener listener) {
        mBackInterceptListener = listener;
    }

    @Override
    public void onResume() {
        setupUnitPreferences();
    }

    private void setupTopSheetToggle() {
        if (mTopSheetHandle != null) {
            mTopSheetHandle.setOnClickListener(view -> setTopSheetTucked(!mIsTopSheetTucked, true));
            final float[] downY = new float[1];
            mTopSheetHandle.setOnTouchListener((view, event) -> {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downY[0] = event.getRawY();
                        return false;
                    case MotionEvent.ACTION_UP:
                        float dy = event.getRawY() - downY[0];
                        float threshold = 24f * view.getResources().getDisplayMetrics().density;
                        if (dy < -threshold && !mIsTopSheetTucked) {
                            setTopSheetTucked(true, true);
                            return true;
                        } else if (dy > threshold && mIsTopSheetTucked) {
                            setTopSheetTucked(false, true);
                            return true;
                        }
                        return false;
                }
                return false;
            });
        }
        if (mGroundTruthCardView != null) {
            final float[] cardDownY = new float[1];
            mGroundTruthCardView.setOnTouchListener((view, event) -> {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        cardDownY[0] = event.getRawY();
                        return false;
                    case MotionEvent.ACTION_UP:
                        float dy = event.getRawY() - cardDownY[0];
                        float threshold = 48f * view.getResources().getDisplayMetrics().density;
                        if (dy < -threshold && !mIsTopSheetTucked) {
                            setTopSheetTucked(true, true);
                            return true;
                        }
                        return false;
                }
                return false;
            });
        }
        if (mSaveGroundTruth != null) {
            mSaveGroundTruth.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                if (bottom > 0 && bottom != oldBottom) {
                    syncCardHeightToContent();
                }
            });
        }
    }

    private void syncCardHeightToContent() {
        if (mGroundTruthCardView == null || mMotionLayout == null || mSaveGroundTruth == null) {
            return;
        }
        mMotionLayout.post(() -> {
            int saveBottom = mSaveGroundTruth.getBottom();
            if (saveBottom <= 0) {
                return;
            }
            float density = mGroundTruthCardView.getResources().getDisplayMetrics().density;
            int topOffset = Math.max(0, mMotionLayout.getTop() - mGroundTruthCardView.getTop());
            int bottomPad = Math.round(14f * density);
            int targetHeight = topOffset + saveBottom + bottomPad;

            ViewGroup.LayoutParams cardLp = mGroundTruthCardView.getLayoutParams();
            if (cardLp.height != targetHeight) {
                cardLp.height = targetHeight;
                mGroundTruthCardView.setLayoutParams(cardLp);
            }
            ViewGroup.LayoutParams motionLp = mMotionLayout.getLayoutParams();
            int targetMotionHeight = saveBottom + bottomPad;
            if (motionLp.height != targetMotionHeight) {
                motionLp.height = targetMotionHeight;
                mMotionLayout.setLayoutParams(motionLp);
            }
            if (mIsTopSheetTucked) {
                setTopSheetTucked(true, false);
            }
        });
    }

    private void setTopSheetTucked(boolean tucked, boolean animate) {
        mIsTopSheetTucked = tucked;
        if (mTopSheetHandleIcon != null) {
            mTopSheetHandleIcon.setText(tucked ? "▼" : "▲");
        }
        if (mTopSheetHandle != null) {
            mTopSheetHandle.setContentDescription(Application.Companion.getApp().getString(
                    tucked ? R.string.expand_ground_truth_inputs : R.string.collapse_ground_truth_inputs));
        }
        if (mBenchmarkTopSheet == null || mBenchmarkCardContainer == null) {
            return;
        }
        mBenchmarkTopSheet.post(() -> {
            float targetY = tucked ? -mBenchmarkCardContainer.getHeight() : 0f;
            if (animate) {
                mBenchmarkTopSheet.animate().translationY(targetY).setDuration(220).start();
            } else {
                mBenchmarkTopSheet.animate().cancel();
                mBenchmarkTopSheet.setTranslationY(targetY);
            }
        });
    }

    public void show() {
        if (mBenchmarkTopSheet != null) {
            mBenchmarkTopSheet.setVisibility(VISIBLE);
        }
        if (mGroundTruthCardView != null) {
            mGroundTruthCardView.setVisibility(VISIBLE);
        }
        if (mMotionLayout != null) {
            mMotionLayout.setVisibility(VISIBLE);
        }
        syncCardHeightToContent();
        if (mSlidingPanel != null && mLastPanelState != null) {
            mSlidingPanel.setPanelState(mLastPanelState);
        }
    }

    public void hide() {
        if (mBenchmarkTopSheet != null) {
            mBenchmarkTopSheet.setVisibility(GONE);
        }
        if (mGroundTruthCardView != null) {
            mGroundTruthCardView.setVisibility(GONE);
        }
        if (mMotionLayout != null) {
            mMotionLayout.setVisibility(GONE);
        }
        if (mSlidingPanel != null) {
            if (mSlidingPanel.getPanelState() != PanelState.HIDDEN) {
                // Save the last visible panel state
                mLastPanelState = mSlidingPanel.getPanelState();
            }
            mSlidingPanel.setPanelState(PanelState.HIDDEN);
        }
    }

    public void onLocationChanged(Location location) {
        mViewModel.addLocation(location);
    }

    /**
     * Add the provided error and estimated accuracy info (from Location) to the graph with the given x-axis index
     * @param index x-axis index
     * @param error
     * @param location
     */
    private void addErrorToGraphs(int index, MeasuredError error, Location location) {
        float horError;
        float horAccuracy;
        if (mPrefDistanceUnits.equalsIgnoreCase(METERS)) {
            horError = error.getError();
            horAccuracy = location.getAccuracy();
        } else {
            // Feet
            horError = (float) LibUIUtils.toFeet(error.getError());
            horAccuracy = (float) LibUIUtils.toFeet(location.getAccuracy());
        }
        addErrorToGraph(index, mErrorChart, horError, horAccuracy);

        if (!Double.isNaN(error.getVertError())) {
            double vertError;
            float vertAccuracy = Float.NaN;
            if (mPrefDistanceUnits.equalsIgnoreCase(METERS)) {
                vertError = Math.abs(error.getVertError());
            } else {
                // Feet
                vertError = LibUIUtils.toFeet(Math.abs(error.getVertError()));
            }
            if (VERSION.SDK_INT >= VERSION_CODES.O) {
                if (mPrefDistanceUnits.equalsIgnoreCase(METERS)) {
                    vertAccuracy = location.getVerticalAccuracyMeters();
                } else {
                    // Feet
                    vertAccuracy = (float) LibUIUtils.toFeet(location.getVerticalAccuracyMeters());
                }
            }

            addErrorToGraph(index, mVertErrorChart, vertError, vertAccuracy);
        }
    }

    private void addErrorToGraph(int index, LineChart chart, double error, float estimatedAccuracy) {
        LineData data = chart.getData();

        if (data != null) {
            ILineDataSet errorSet = data.getDataSetByIndex(ERROR_SET);
            ILineDataSet estimatedSet = data.getDataSetByIndex(ESTIMATED_ACCURACY_SET);
            // errorSet.addEntry(...); // can be called as well

            if (errorSet == null) {
                errorSet = createGraphDataSet(ERROR_SET);
                data.addDataSet(errorSet);
            }
            if (estimatedSet == null && !Float.isNaN(estimatedAccuracy)) {
                estimatedSet = createGraphDataSet(ESTIMATED_ACCURACY_SET);
                data.addDataSet(estimatedSet);
            }

            data.addEntry(new Entry(index, (float) error), ERROR_SET);
            if (!Float.isNaN(estimatedAccuracy)) {
                data.addEntry(new Entry(index, estimatedAccuracy), ESTIMATED_ACCURACY_SET);
            }
            data.notifyDataChanged();

            // let the chart know it's data has changed
            chart.notifyDataSetChanged();

            // limit the number of visible entries
            chart.setVisibleXRangeMaximum(40);
            // chart.setVisibleYRange(30, AxisDependency.LEFT);

            // move to the latest entry
            chart.moveViewToX(data.getEntryCount());

            // this automatically refreshes the chart (calls invalidate())
            // chart.moveViewTo(data.getXValCount()-7, 55f,
            // AxisDependency.LEFT);
        }
    }

    /**
     * Creates a graph dataset, for error if set is ERROR_SET, or for estimated accuracy if ESTIMATED_ACCURACY_SET
     * @param setType creates a data set for error if set is ERROR_SET, and for estimated accuracy if ESTIMATED_ACCURACY_SET
     * @return a graph dataset
     */
    private LineDataSet createGraphDataSet(int setType) {
        String label;
        if (setType == ERROR_SET) {
            label = Application.Companion.getApp().getResources().getString(R.string.measured_error_graph_label);
        } else {
            label = Application.Companion.getApp().getResources().getString(R.string.estimated_accuracy_graph_label);
        }

        LineDataSet set = new LineDataSet(null, label);
        set.setAxisDependency(AxisDependency.LEFT);
        if (setType == ERROR_SET) {
            set.setColor(Color.RED);
        } else {
            set.setColor(ColorTemplate.getHoloBlue());
        }
        set.setCircleColor(Color.BLACK);
        set.setLineWidth(2f);
        set.setCircleRadius(2f);
        set.setFillAlpha(65);
        set.setFillColor(ColorTemplate.getHoloBlue());
        set.setHighLightColor(Color.rgb(244, 117, 117));
        set.setValueTextSize(9f);
        set.setDrawValues(false);
        return set;
    }

    @Override
    public void onMapClick(Location location) {
        if (!mViewModel.getBenchmarkCardCollapsed()) {
            updateGroundTruthEditTexts(location);
        }
    }

    private void updateGroundTruthEditTexts(Location location) {
        mLatText.getEditText().setText(Application.Companion.getApp().getString(R.string.benchmark_lat_long, location.getLatitude()));
        mLongText.getEditText().setText(Application.Companion.getApp().getString(R.string.benchmark_lat_long, location.getLongitude()));

        if (location.hasAltitude()) {
            mAltText.getEditText().setText(Application.Companion.getApp().getString(R.string.benchmark_alt, location.getAltitude()));
        }
    }

    /**
     * Returns true if there is a test in progress to measure accuracy, and false if there is not
     * @return true if there is a test in progress to measure accuracy, and false if there is not
     */
    private boolean isTestInProgress() {
        return mViewModel.getBenchmarkCardCollapsed();
    }

    private void setupUnitPreferences() {
        SharedPreferences settings = Application.Companion.getPrefs();
        Application app = Application.Companion.getApp();

        String prefDistanceUnits = settings
                .getString(app.getString(R.string.pref_key_preferred_distance_units_v2), METERS);
        if (mPrefDistanceUnits != null && !prefDistanceUnits.equals(mPrefDistanceUnits)) {
            // Units have changed since the graphs were originally initialized - reload data
            mPrefDistanceUnits = prefDistanceUnits;
            restoreGraphData();
        } else {
            mPrefDistanceUnits = prefDistanceUnits;
        }
        initChartUnits(mErrorChart);
        initChartUnits(mVertErrorChart);
    }

    private void setupSlidingPanel() {
        mSlidingPanel.addPanelSlideListener(new PanelSlideListener() {

            @Override
            public void onPanelStateChanged(View panel, PanelState previousState, PanelState newState) {
                if (previousState == PanelState.HIDDEN) {
                    return;
                }

                switch (newState) {
                    case EXPANDED:
                        onPanelExpanded(panel);
                        break;
                    case COLLAPSED:
                        onPanelCollapsed(panel);
                        break;
                    case ANCHORED:
                        onPanelAnchored(panel);
                        break;
                    case HIDDEN:
                        onPanelHidden(panel);
                        break;
                }
                mIsBackIntercepting = (newState == PanelState.EXPANDED || newState == PanelState.ANCHORED);
                if (mBackInterceptListener != null) {
                    mBackInterceptListener.onBackInterceptChanged(mIsBackIntercepting);
                }
            }

            @Override
            public void onPanelSlide(View panel, float slideOffset) {
                Log.d(TAG, "onPanelSlide, offset " + slideOffset);
                setPanelHeaderRadius(slideOffset);
            }

            public void onPanelExpanded(View panel) {
                Log.d(TAG, "onPanelExpanded");
            }

            public void onPanelCollapsed(View panel) {
                Log.d(TAG, "onPanelCollapsed");
            }

            public void onPanelAnchored(View panel) {
                Log.d(TAG, "onPanelAnchored");
            }

            public void onPanelHidden(View panel) {
                Log.d(TAG, "onPanelHidden");
            }
        });
    }

    private void setPanelHeaderRadius(float slideOffset) {
        final float ANIMATE_THRESHOLD_PERCENT = 0.5f;
        // Only animate the corner radius if the panel is over ANIMATE_THRESHOLD_PERCENT expanded
        if (slideOffset < ANIMATE_THRESHOLD_PERCENT) {
            return;
        }
        float newOffset = MathUtils.mapToRange(slideOffset, ANIMATE_THRESHOLD_PERCENT, 1.0f, 0f, 1.0f);
        GradientDrawable shape =  new GradientDrawable();
        float[] corners = new float[8];
        float radius = (1 - newOffset) * Application.Companion.getApp().getResources().getDimensionPixelSize(R.dimen.ground_truth_sliding_header_corner_radius);
        corners[0] = radius;
        corners[1] = radius;
        corners[2] = radius;
        corners[3] = radius;
        corners[4] = 0;
        corners[5] = 0;
        corners[6] = 0;
        corners[7] = 0;
        shape.setCornerRadii(corners);
        shape.setColor(Application.Companion.getApp().getResources().getColor(R.color.colorPrimary));
        mSlidingPanelHeader.setBackground(shape);
    }
}
