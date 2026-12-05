package main

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"strconv"
	"strings"
	"time"

	"github.com/pocketbase/pocketbase/apis"
	"github.com/pocketbase/pocketbase/core"
)

// Places for the location reminders: search a place by name and find the address of a point, in Persian.
// Neshan (an Iranian map service) answers when its key is set in the admin panel (settings → neshan_api_key);
// otherwise OpenStreetMap's Nominatim answers (no key, light use). The phone never sees the key.

type geoPlace struct {
	Title   string  `json:"title"`
	Address string  `json:"address"`
	Lat     float64 `json:"lat"`
	Lng     float64 `json:"lng"`
}

func neshanKey(app core.App) string {
	if records, err := app.FindAllRecords("settings"); err == nil && len(records) > 0 {
		return strings.TrimSpace(records[0].GetString("neshan_api_key"))
	}
	return ""
}

func geoCoords(e *core.RequestEvent) (float64, float64, bool) {
	lat, err1 := strconv.ParseFloat(e.Request.URL.Query().Get("lat"), 64)
	lng, err2 := strconv.ParseFloat(e.Request.URL.Query().Get("lng"), 64)
	return lat, lng, err1 == nil && err2 == nil && lat >= -90 && lat <= 90 && lng >= -180 && lng <= 180
}

func geoGet(ctx context.Context, rawURL string, headers map[string]string, out any) error {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, rawURL, nil)
	if err != nil {
		return err
	}
	req.Header.Set("User-Agent", "YadimoServer/1.0 (reminder app)")
	req.Header.Set("Accept-Language", "fa")
	for k, v := range headers {
		req.Header.Set(k, v)
	}
	res, err := http.DefaultClient.Do(req)
	if err != nil {
		return err
	}
	defer res.Body.Close()
	raw, err := io.ReadAll(io.LimitReader(res.Body, 512<<10))
	if err != nil {
		return err
	}
	if res.StatusCode != http.StatusOK {
		return fmt.Errorf("geo %d", res.StatusCode)
	}
	return json.Unmarshal(raw, out)
}

func handleGeoSearch(e *core.RequestEvent) error {
	q := strings.TrimSpace(e.Request.URL.Query().Get("q"))
	if q == "" || len([]rune(q)) > 100 {
		return apis.NewBadRequestError("نام مکان نامعتبر است", nil)
	}
	lat, lng, near := geoCoords(e)
	ctx, cancel := context.WithTimeout(e.Request.Context(), 12*time.Second)
	defer cancel()
	places, err := geoSearch(ctx, neshanKey(e.App), q, lat, lng, near)
	if err != nil {
		e.App.Logger().Warn("geo search", "error", err)
		return apis.NewApiError(http.StatusBadGateway, "جست‌وجوی مکان الان در دسترس نیست", nil)
	}
	return e.JSON(http.StatusOK, map[string]any{"items": places})
}

func geoSearch(ctx context.Context, key, q string, lat, lng float64, near bool) ([]geoPlace, error) {
	if key != "" {
		if !near { // Neshan searches around a point; Tehran when the phone sent none
			lat, lng = 35.6997, 51.3380
		}
		var data struct {
			Items []struct {
				Title    string `json:"title"`
				Address  string `json:"address"`
				Location struct {
					X float64 `json:"x"`
					Y float64 `json:"y"`
				} `json:"location"`
			} `json:"items"`
		}
		u := fmt.Sprintf("https://api.neshan.org/v1/search?term=%s&lat=%f&lng=%f", url.QueryEscape(q), lat, lng)
		if err := geoGet(ctx, u, map[string]string{"Api-Key": key}, &data); err == nil {
			out := make([]geoPlace, 0, len(data.Items))
			for _, it := range data.Items {
				out = append(out, geoPlace{Title: it.Title, Address: it.Address, Lat: it.Location.Y, Lng: it.Location.X})
				if len(out) == 15 {
					break
				}
			}
			return out, nil
		}
	}
	var data []struct {
		Name    string `json:"name"`
		Display string `json:"display_name"`
		Lat     string `json:"lat"`
		Lon     string `json:"lon"`
	}
	u := "https://nominatim.openstreetmap.org/search?format=jsonv2&accept-language=fa&limit=10&q=" + url.QueryEscape(q)
	if near {
		// prefer results around the phone (about 60 km), without excluding the rest
		u += fmt.Sprintf("&viewbox=%f,%f,%f,%f", lng-0.6, lat+0.6, lng+0.6, lat-0.6)
	} else {
		u += "&countrycodes=ir"
	}
	if err := geoGet(ctx, u, nil, &data); err != nil {
		return nil, err
	}
	out := make([]geoPlace, 0, len(data))
	for _, it := range data {
		la, _ := strconv.ParseFloat(it.Lat, 64)
		lo, _ := strconv.ParseFloat(it.Lon, 64)
		title := it.Name
		if title == "" {
			title = strings.Split(it.Display, "،")[0]
		}
		out = append(out, geoPlace{Title: title, Address: it.Display, Lat: la, Lng: lo})
	}
	return out, nil
}

func handleGeoReverse(e *core.RequestEvent) error {
	lat, lng, ok := geoCoords(e)
	if !ok {
		return apis.NewBadRequestError("مختصات نامعتبر است", nil)
	}
	ctx, cancel := context.WithTimeout(e.Request.Context(), 12*time.Second)
	defer cancel()
	if key := neshanKey(e.App); key != "" {
		var data struct {
			Formatted string `json:"formatted_address"`
		}
		u := fmt.Sprintf("https://api.neshan.org/v5/reverse?lat=%f&lng=%f", lat, lng)
		if err := geoGet(ctx, u, map[string]string{"Api-Key": key}, &data); err == nil && data.Formatted != "" {
			return e.JSON(http.StatusOK, map[string]any{"address": data.Formatted})
		}
	}
	var data struct {
		Display string `json:"display_name"`
	}
	u := fmt.Sprintf("https://nominatim.openstreetmap.org/reverse?format=jsonv2&accept-language=fa&zoom=18&lat=%f&lon=%f", lat, lng)
	if err := geoGet(ctx, u, nil, &data); err != nil {
		e.App.Logger().Warn("geo reverse", "error", err)
		return apis.NewApiError(http.StatusBadGateway, "نشانی الان در دسترس نیست", nil)
	}
	return e.JSON(http.StatusOK, map[string]any{"address": data.Display})
}
